import path from "node:path";
import { pathToFileURL } from "node:url";
import cors from "cors";
import express from "express";
import helmet from "helmet";
import { z } from "zod";
import { enrichMerchant, parseCsvStatement } from "./enricher.js";
import { buildFallbackRates, FxUnavailableError, fetchFxRates, isKnownFallbackBase } from "./fx.js";
import { buildAppUpdateManifest, resolveLatestApkPath } from "./updates.js";

const enrichRequestSchema = z.object({
  items: z
    .array(
      z.object({
        merchant: z.string().min(1).max(200),
        note: z.string().max(400).optional().default(""),
      })
    )
    .min(1)
    .max(50),
});

const csvImportSchema = z.object({
  csv: z.string().min(1).max(500_000),
  defaultCurrency: z.string().length(3).optional().default("USD"),
});

export interface AppOptions {
  /**
   * `/v1/enrich` and `/v1/import/csv` are not used by the Android app. They stay off unless this (or the
   * ENABLE_LEGACY_ENDPOINTS=1 environment variable) turns them on, so a public free-tier service does not
   * expose unauthenticated endpoints nobody needs.
   */
  legacyEndpoints?: boolean;
}

/** Fixed-window limiter keyed by caller address. Memory stays bounded without ever resetting everyone at once. */
export function createRateLimiter(maxRequests: number, windowMs = 60_000, maxKeys = 2000) {
  const buckets = new Map<string, { count: number; resetAt: number }>();
  return (key: string, now = Date.now()): boolean => {
    let bucket = buckets.get(key);
    if (!bucket || bucket.resetAt <= now) {
      if (buckets.size >= maxKeys) {
        // Drop expired windows first, then the oldest callers; live counters of the rest are untouched.
        for (const [k, b] of buckets) if (b.resetAt <= now) buckets.delete(k);
        for (const k of buckets.keys()) {
          if (buckets.size < maxKeys) break;
          buckets.delete(k);
        }
      }
      bucket = { count: 0, resetAt: now + windowMs };
      buckets.set(key, bucket);
    }
    bucket.count += 1;
    return bucket.count <= maxRequests;
  };
}

export function createApp(options: AppOptions = {}) {
  const legacyEndpoints = options.legacyEndpoints ?? process.env.ENABLE_LEGACY_ENDPOINTS === "1";
  const app = express();
  app.set("trust proxy", 1);
  app.use(helmet());
  app.use(cors());
  app.use(express.json({ limit: "512kb" }));

  // Lightweight bounded rate limiter to protect free-tier quota from abuse.
  const withinGeneralLimit = createRateLimiter(120);
  // The rates route can cost an upstream call, so it has its own, smaller allowance.
  const withinFxLimit = createRateLimiter(20);
  app.use((req, res, next) => {
    if (req.path === "/health") {
      next();
      return;
    }
    const key = req.ip || "unknown";
    if (!withinGeneralLimit(key) || (req.path === "/v1/fx/rates" && !withinFxLimit(key))) {
      res.status(429).json({ error: "Rate limit exceeded; retry shortly" });
      return;
    }
    next();
  });

  app.get("/health", (_req, res) => {
    res.json({
      status: "ok",
      service: "ledgerflow-api",
      tier: "free",
      offlineCompatible: true,
      timestamp: new Date().toISOString(),
    });
  });

  app.get("/v1/app/update", (_req, res) => {
    const manifest = buildAppUpdateManifest();
    if (!manifest) {
      res.status(503).json({ error: "Update manifest not configured on this host" });
      return;
    }
    res.setHeader("Cache-Control", "no-store");
    res.json(manifest);
  });

  app.get("/v1/app/download/latest.apk", (_req, res) => {
    const apkPath = resolveLatestApkPath();
    if (!apkPath) {
      res.status(404).json({ error: "No local release APK configured on this host" });
      return;
    }
    res.sendFile(apkPath, {
      headers: {
        "Content-Type": "application/vnd.android.package-archive",
        "Content-Disposition": 'attachment; filename="ledgerflow-update.apk"',
        "Cache-Control": "no-store",
      },
    });
  });

  app.get("/v1/fx/rates", async (req, res) => {
    const rawBase = typeof req.query.base === "string" ? req.query.base : "USD";
    if (!/^[A-Za-z]{3}$/.test(rawBase)) {
      res.status(400).json({ error: "base must be a 3-letter currency code" });
      return;
    }
    const base = rawBase.toUpperCase();
    try {
      res.json(await fetchFxRates(base));
    } catch (error) {
      if (!(error instanceof FxUnavailableError)) throw error;
      // Never answer with made-up numbers as if they were rates. The approximate table is only handed out
      // when the caller explicitly asks for it, and it says what it is.
      if (req.query.allowFallback === "1" && isKnownFallbackBase(base)) {
        res.json(buildFallbackRates(base));
        return;
      }
      res.status(503).json({ error: "Live exchange rates are unavailable right now", source: "unavailable" });
    }
  });

  if (legacyEndpoints) registerLegacyEndpoints(app);

  // Unknown routes and malformed bodies get a short JSON answer, never a stack trace.
  app.use((_req: express.Request, res: express.Response) => {
    res.status(404).json({ error: "Not found" });
  });
  app.use((err: unknown, _req: express.Request, res: express.Response, _next: express.NextFunction) => {
    const status = typeof (err as { status?: unknown })?.status === "number" ? (err as { status: number }).status : 500;
    res.status(status >= 400 && status < 600 ? status : 500).json({ error: status === 500 ? "Internal error" : "Bad request" });
  });

  return app;
}

function registerLegacyEndpoints(app: express.Express) {
  app.post("/v1/enrich", (req, res) => {
    const parsed = enrichRequestSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: "Invalid enrichment payload", details: parsed.error.flatten() });
      return;
    }
    const results = parsed.data.items.map((item) => enrichMerchant(item.merchant, item.note));
    res.json({ count: results.length, items: results });
  });

  app.post("/v1/import/csv", (req, res) => {
    const parsed = csvImportSchema.safeParse(req.body);
    if (!parsed.success) {
      res.status(400).json({ error: "Invalid CSV payload", details: parsed.error.flatten() });
      return;
    }
    const rows = parseCsvStatement(parsed.data.csv, parsed.data.defaultCurrency);
    res.json({ importedCount: rows.length, rows });
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  process.env.NODE_ENV ??= "production";
  const port = Number.parseInt(process.env.PORT ?? "10000", 10);
  const app = createApp();
  app.listen(port, () => {
    console.log(`ledgerflow-api listening on :${port}`);
  });
}
