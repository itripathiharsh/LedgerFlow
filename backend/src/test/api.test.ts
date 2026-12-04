import assert from "node:assert/strict";
import test from "node:test";
import { enrichMerchant, minorUnitsPerMajor, parseCsvStatement } from "../enricher.js";
import { buildFallbackRates, fetchFxRates, FxUnavailableError, resetFxStateForTests } from "../fx.js";
import { createApp, createRateLimiter } from "../server.js";
import { buildAppUpdateManifest } from "../updates.js";

test("enrichMerchant cleans POS suffixes and categorizes common merchants", () => {
  const coffee = enrichMerchant("Blue Bottle Coffee #421");
  assert.equal(coffee.cleanMerchant, "Blue Bottle Coffee");
  assert.equal(coffee.suggestedCategory, "Dining & Coffee");
  assert.equal(coffee.autoRuleMatched, true);

  const groceries = enrichMerchant("Whole Foods Market *99AB");
  assert.equal(groceries.cleanMerchant, "Whole Foods Market");
  assert.equal(groceries.suggestedCategory, "Groceries");
});

test("parseCsvStatement parses signed CSV and skips zero or invalid rows", () => {
  const csv = [
    "Date,Description,Amount,Currency,Note",
    "2026-11-24,\"Trader Joe's, Market\",-48.50,USD,Weekly groceries",
    "2026-11-24,City Garage,(12.75),USD,Parking",
    "2026-11-25,Employer Payroll,2710.00,USD,Paycheck",
    "2026-11-25,Noise Row,0.00,USD,Ignored",
  ].join("\n");

  const parsed = parseCsvStatement(csv);
  assert.equal(parsed.length, 3);
  assert.equal(parsed[0].amountMinor, -4850);
  assert.equal(parsed[0].txType, "EXPENSE");
  assert.equal(parsed[0].suggestedCategory, "Groceries");
  assert.equal(parsed[1].amountMinor, -1275);
  assert.equal(parsed[1].txType, "EXPENSE");
  assert.equal(parsed[2].amountMinor, 271000);
  assert.equal(parsed[2].txType, "INCOME");
});

test("parseCsvStatement keeps yen whole instead of scaling it to hundredths", () => {
  const csv = [
    "Date,Description,Amount,Currency",
    "2026-11-24,Ramen,-1500,JPY",
    "2026-11-24,Book,-12.50,USD",
  ].join("\n");

  const parsed = parseCsvStatement(csv);
  assert.equal(parsed[0].amountMinor, -1500);
  assert.equal(parsed[1].amountMinor, -1250);
  assert.equal(parseCsvStatement("Description,Amount\nTrain,-220", "JPY")[0].amountMinor, -220);
});

test("buildFallbackRates returns normalized cross rates without internet", () => {
  const eurBase = buildFallbackRates("EUR");
  assert.equal(eurBase.base, "EUR");
  assert.equal(eurBase.source, "offline-fallback");
  assert.equal(eurBase.rates.EUR, 1);
  assert.ok(eurBase.rates.USD > 1);
  // The offline table says plainly that it is approximate, and refuses bases it has no numbers for.
  assert.equal(eurBase.stale, true);
  assert.ok(eurBase.note);
  assert.throws(() => buildFallbackRates("XYZ"), FxUnavailableError);
});

test("fetchFxRates never invents rates: an upstream failure is an error, not a 200 with fake numbers", async () => {
  resetFxStateForTests();
  const realFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = (async () => {
    calls++;
    throw new Error("network down");
  }) as typeof fetch;
  try {
    await assert.rejects(() => fetchFxRates("USD"), FxUnavailableError);
    // The failure is remembered briefly so a stream of callers does not hammer the free upstream.
    await assert.rejects(() => fetchFxRates("USD"), FxUnavailableError);
    assert.equal(calls, 1);
  } finally {
    globalThis.fetch = realFetch;
    resetFxStateForTests();
  }
});

test("fetchFxRates shares one upstream call between simultaneous requests and caches the answer", async () => {
  resetFxStateForTests();
  const realFetch = globalThis.fetch;
  let calls = 0;
  globalThis.fetch = (async () => {
    calls++;
    await new Promise((r) => setTimeout(r, 20));
    return new Response(JSON.stringify({ base: "USD", date: "2026-12-03", rates: { INR: 90 } }), { status: 200 });
  }) as typeof fetch;
  try {
    const [a, b] = await Promise.all([fetchFxRates("USD"), fetchFxRates("USD")]);
    assert.equal(a.source, "frankfurter");
    assert.equal(b.rates.INR, 90);
    await fetchFxRates("USD");
    assert.equal(calls, 1);
  } finally {
    globalThis.fetch = realFetch;
    resetFxStateForTests();
  }
});

test("the rates route answers 503 when live rates are down, and only serves the marked table on request", async () => {
  resetFxStateForTests();
  const realFetch = globalThis.fetch;
  globalThis.fetch = (async () => {
    throw new Error("network down");
  }) as typeof fetch;
  const server = createApp().listen(0);
  const addr = server.address();
  assert.ok(addr && typeof addr === "object");
  const baseUrl = `http://127.0.0.1:${addr.port}`;
  const nativeFetch = realFetch;
  try {
    const down = await nativeFetch(`${baseUrl}/v1/fx/rates?base=USD`);
    assert.equal(down.status, 503);
    const opted = await nativeFetch(`${baseUrl}/v1/fx/rates?base=EUR&allowFallback=1`);
    assert.equal(opted.status, 200);
    const body = (await opted.json()) as { source: string; stale?: boolean };
    assert.equal(body.source, "offline-fallback");
    assert.equal(body.stale, true);
    const unknown = await nativeFetch(`${baseUrl}/v1/fx/rates?base=XYZ&allowFallback=1`);
    assert.equal(unknown.status, 503);
    const invalid = await nativeFetch(`${baseUrl}/v1/fx/rates?base=TOOLONG`);
    assert.equal(invalid.status, 400);
  } finally {
    globalThis.fetch = realFetch;
    resetFxStateForTests();
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});

test("rate limiter evicts the oldest callers instead of resetting everyone's counters", () => {
  const allow = createRateLimiter(2, 60_000, 3);
  const now = 1_000;
  assert.equal(allow("victim", now), true);
  assert.equal(allow("victim", now), true);
  assert.equal(allow("victim", now), false); // over the limit
  // Many other addresses show up; the cap forces evictions.
  for (let i = 0; i < 10; i++) allow(`other-${i}`, now);
  // The victim was one of the oldest keys and may be evicted, but a counter that is still held must be kept:
  // the most recent callers are still tracked and still limited.
  assert.equal(allow("other-9", now), true);
  assert.equal(allow("other-9", now), false);
  // Expired windows are dropped and start fresh.
  assert.equal(allow("other-9", now + 61_000), true);
});

test("legacy endpoints are off unless enabled, malformed bodies get JSON without a stack trace", async () => {
  const plain = createApp().listen(0);
  const plainAddr = plain.address();
  assert.ok(plainAddr && typeof plainAddr === "object");
  const legacy = createApp({ legacyEndpoints: true }).listen(0);
  const legacyAddr = legacy.address();
  assert.ok(legacyAddr && typeof legacyAddr === "object");
  try {
    const off = await fetch(`http://127.0.0.1:${plainAddr.port}/v1/enrich`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ items: [{ merchant: "Spotify" }] }),
    });
    assert.equal(off.status, 404);
    const bad = await fetch(`http://127.0.0.1:${legacyAddr.port}/v1/enrich`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: "{not json",
    });
    assert.equal(bad.status, 400);
    const text = await bad.text();
    assert.ok(!text.includes("at "), "no stack trace in the response");
    assert.ok(!text.includes("node_modules"));
  } finally {
    await new Promise<void>((resolve) => plain.close(() => resolve()));
    await new Promise<void>((resolve) => legacy.close(() => resolve()));
  }
});

test("enrichMerchant matches whole words only", () => {
  assert.equal(enrichMerchant("Parent Teacher Fund").suggestedCategory, "General");
  assert.equal(enrichMerchant("Waterstones Books").suggestedCategory, "General");
  assert.equal(enrichMerchant("Smart Phone Repair").suggestedCategory, "General");
  assert.equal(enrichMerchant("Monthly Rent").suggestedCategory, "Housing & Bills");
  assert.equal(enrichMerchant("Walmart #5").suggestedCategory, "Groceries");
});

test("CSV amounts follow each currency's minor units", () => {
  assert.equal(minorUnitsPerMajor("KRW"), 1);
  assert.equal(minorUnitsPerMajor("KWD"), 1000);
  assert.equal(minorUnitsPerMajor("USD"), 100);
  const parsed = parseCsvStatement("Description,Amount,Currency\nKimchi,-4500,KRW\nOil,-1.250,KWD");
  assert.equal(parsed[0].amountMinor, -4500);
  assert.equal(parsed[1].amountMinor, -1250);
});

test("Express API endpoints respond cleanly with validation and no fake sandbox endpoints", async () => {
  const app = createApp({ legacyEndpoints: true });
  const server = app.listen(0);
  const addr = server.address();
  assert.ok(addr && typeof addr === "object");
  const baseUrl = `http://127.0.0.1:${addr.port}`;

  try {
    const health = await fetch(`${baseUrl}/health`);
    assert.equal(health.status, 200);
    const healthJson = (await health.json()) as { status: string; offlineCompatible: boolean };
    assert.equal(healthJson.status, "ok");
    assert.equal(healthJson.offlineCompatible, true);

    const badEnrich = await fetch(`${baseUrl}/v1/enrich`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ items: [] }),
    });
    assert.equal(badEnrich.status, 400);

    const goodEnrich = await fetch(`${baseUrl}/v1/enrich`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ items: [{ merchant: "Spotify Family #1" }] }),
    });
    assert.equal(goodEnrich.status, 200);
    const enrichJson = (await goodEnrich.json()) as { count: number; items: Array<{ suggestedCategory: string }> };
    assert.equal(enrichJson.count, 1);
    assert.equal(enrichJson.items[0].suggestedCategory, "Subscriptions");

    // Unconfigured update manifest returns 503 instead of fake version metadata
    const updateRes = await fetch(`${baseUrl}/v1/app/update`);
    assert.equal(updateRes.status, 503);

    // Fake Open Banking sandbox route removed cleanly (404)
    const removedSandbox = await fetch(`${baseUrl}/v1/open-banking/sandbox/connect`, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ providerCode: "Test", currency: "USD" }),
    });
    assert.equal(removedSandbox.status, 404);

    const downloadMissing = await fetch(`${baseUrl}/v1/app/download/latest.apk`);
    assert.equal(downloadMissing.status, 404);

    // Rate-limit regression: verify sliding window triggers 429 cleanly after burst
    let sawRateLimit = false;
    for (let i = 0; i < 125; i++) {
      const r = await fetch(`${baseUrl}/v1/app/download/latest.apk`);
      if (r.status === 429) {
        sawRateLimit = true;
        break;
      }
    }
    assert.equal(sawRateLimit, true);
  } finally {
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});

test("buildAppUpdateManifest requires valid config and parses release env metadata", () => {
  assert.equal(buildAppUpdateManifest({}), null);

  const manifest = buildAppUpdateManifest({
    LATEST_VERSION_CODE: "4",
    LATEST_VERSION_NAME: "1.2.0",
    LATEST_APK_URL: "https://example.org/ledgerflow.apk",
    LATEST_APK_SHA256: "ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789",
    LATEST_SIGNING_CERT_SHA256: "0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF",
    LATEST_APK_SIZE_BYTES: "4231266",
    LATEST_RELEASE_NOTES: "Improved sync|Vault security hardening",
    LATEST_UPDATE_MANDATORY: "false",
  });
  assert.ok(manifest);
  assert.equal(manifest.versionCode, 4);
  assert.equal(manifest.versionName, "1.2.0");
  assert.equal(manifest.sha256, "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789");
  assert.deepEqual(manifest.releaseNotes, ["Improved sync", "Vault security hardening"]);
  assert.equal(manifest.mandatory, false);
});
