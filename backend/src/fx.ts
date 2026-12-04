export interface FxRatesResponse {
  base: string;
  source: "frankfurter" | "offline-fallback";
  updatedAt: string;
  rates: Record<string, number>;
  /** Only on the offline table: these numbers are approximate and must never be shown as live rates. */
  stale?: true;
  note?: string;
}

/** Live rates could not be fetched, and no approximate table is allowed (or exists for the base). */
export class FxUnavailableError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "FxUnavailableError";
  }
}

const USD_BASE_RATES: Record<string, number> = {
  USD: 1.0,
  EUR: 0.925,
  GBP: 0.79,
  INR: 84.4,
  JPY: 154.2,
  CAD: 1.4,
  AUD: 1.54,
  CHF: 0.88,
  CZK: 23.4,
  PLN: 4.1,
  SGD: 1.34,
  AED: 3.6725,
};

interface CacheEntry {
  data: FxRatesResponse;
  expiresAt: number;
}

const cache = new Map<string, CacheEntry>();
const failures = new Map<string, number>();
const inFlight = new Map<string, Promise<FxRatesResponse>>();
const MAX_CACHE_BASES = 20;
const SIX_HOURS_MS = 6 * 60 * 60 * 1000;
/** After an upstream failure, do not ask again for this long: each ask costs up to 3.5 s of the free upstream. */
const FAILURE_BACKOFF_MS = 60 * 1000;

export function isKnownFallbackBase(base: string): boolean {
  return Object.prototype.hasOwnProperty.call(USD_BASE_RATES, base.toUpperCase());
}

/**
 * A small hardcoded table for when the live source is down. It is clearly marked (`source`, `stale`, `note`)
 * and only exists for the bases in the table: any other base would be a made-up number, so it is refused.
 */
export function buildFallbackRates(base: string): FxRatesResponse {
  const normalizedBase = base.toUpperCase();
  if (!isKnownFallbackBase(normalizedBase)) {
    throw new FxUnavailableError(`No offline rates for ${normalizedBase}`);
  }
  const baseFactor = USD_BASE_RATES[normalizedBase];
  const rates: Record<string, number> = {};
  for (const [code, usdRate] of Object.entries(USD_BASE_RATES)) {
    rates[code] = Number((usdRate / baseFactor).toFixed(6));
  }
  return {
    base: normalizedBase,
    source: "offline-fallback",
    updatedAt: new Date().toISOString(),
    rates,
    stale: true,
    note: "Approximate built-in rates; not live market data.",
  };
}

async function fetchLive(normalizedBase: string, now: number): Promise<FxRatesResponse> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), 3500);
  try {
    const res = await fetch(`https://api.frankfurter.dev/v1/latest?base=${encodeURIComponent(normalizedBase)}`, {
      signal: controller.signal,
    });
    if (!res.ok) {
      throw new Error(`Upstream status ${res.status}`);
    }
    const json = (await res.json()) as { base?: string; date?: string; rates?: Record<string, number> };
    if (!json.rates || typeof json.rates !== "object") {
      throw new Error("Missing rates payload");
    }
    const result: FxRatesResponse = {
      base: normalizedBase,
      source: "frankfurter",
      updatedAt: json.date ? `${json.date}T00:00:00Z` : new Date().toISOString(),
      rates: { ...json.rates, [normalizedBase]: 1.0 },
    };
    if (cache.size >= MAX_CACHE_BASES && !cache.has(normalizedBase)) {
      const oldestKey = cache.keys().next().value;
      if (oldestKey !== undefined) cache.delete(oldestKey);
    }
    cache.set(normalizedBase, { data: result, expiresAt: now + SIX_HOURS_MS });
    failures.delete(normalizedBase);
    return result;
  } catch {
    failures.set(normalizedBase, now + FAILURE_BACKOFF_MS);
    throw new FxUnavailableError("Live rates are unavailable right now");
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Live rates only (cached for six hours). Throws [FxUnavailableError] instead of inventing numbers; callers
 * that can tolerate approximate rates ask for [buildFallbackRates] themselves and say so.
 */
export async function fetchFxRates(base = "USD"): Promise<FxRatesResponse> {
  const normalizedBase = base.toUpperCase();
  const now = Date.now();
  const cached = cache.get(normalizedBase);
  if (cached && cached.expiresAt > now) {
    return cached.data;
  }
  const blockedUntil = failures.get(normalizedBase);
  if (blockedUntil !== undefined && blockedUntil > now) {
    throw new FxUnavailableError("Live rates are unavailable right now");
  }
  // One upstream call per base at a time, however many requests are waiting.
  const pending = inFlight.get(normalizedBase);
  if (pending) return pending;
  const request = fetchLive(normalizedBase, now).finally(() => inFlight.delete(normalizedBase));
  inFlight.set(normalizedBase, request);
  return request;
}

/** For tests. */
export function resetFxStateForTests(): void {
  cache.clear();
  failures.clear();
  inFlight.clear();
}
