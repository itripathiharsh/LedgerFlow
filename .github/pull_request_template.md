## What and why

<!-- One or two sentences. Link the audit finding (e.g. S-01) or issue. -->

## Checklist (all required, delete a line only with a reason)

- [ ] **Regression test**: a bug fix includes a test that fails without the fix (see docs/ENGINEERING.md, "Fixing a bug").
- [ ] **Hindi added**: every new `tr("...")` literal has an entry appended at the END of `assets/i18n/hi.tsv`. No English text reaches the user outside `tr()`.
- [ ] **Money is `Long` minor units**: no `Double`/`Float` amounts; multi-table writes go through a `*Atomic` function / `withTransaction`.
- [ ] **Room schema changed?** New migration + exported `schemas/.../N.json` + a `MigrationChainTest` case. Old schema files untouched.
- [ ] **Manifest / PendingIntent changed?** Nothing new is `exported="true"` without a permission; every PendingIntent chooses `FLAG_IMMUTABLE` or `FLAG_MUTABLE`.
- [ ] **No edits on the `release` branch.** This PR targets `develop` (only `develop` is ever merged into `release`, by a deliberate release).
- [ ] `bash scripts/verify.sh schema` (fast) passes locally; `bash scripts/verify.sh android` for anything touching logic.
- [ ] Guard baselines (`android/app/src/test/guard-baselines/`) did not grow. If one had to, say why here.
