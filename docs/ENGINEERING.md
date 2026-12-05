# LedgerFlow engineering guide: the guards

The 2026-12 audit found 351 problems. Most came from a few repeating patterns (see `audit/AUDIT.md`, "Cross-cutting
themes"). Fixing them once is not enough, so each pattern now has an automated guard that fails the build when someone
reintroduces it. This page says what the guards are, how to run them, and what to do when one fails.

## Run the same thing CI runs

```
bash scripts/verify.sh schema            # fast: guards + real migrations, a few minutes
bash scripts/verify.sh android           # unit tests + lint + Play compile
bash scripts/verify.sh                   # everything CI runs (manifest, schema, android, release, backend)
powershell scripts/verify.ps1 schema     # same, on Windows without Git Bash on the PATH for scripts
```

`.github/workflows/ci.yml` calls these very steps (one per job), and `CiParityGuardTest` fails if a step is missing from
CI or from either script. Memory-starved machine? `VERIFY_JVMARGS="-Xmx3500m"` (default) and `VERIFY_OFFLINE=1` are
honoured. Pull requests follow `.github/pull_request_template.md`; `release` only ever receives `develop`
(`branch-policy` CI job, `WORKFLOW.md`).

## The guards

All are plain JUnit under `android/app/src/test/java/com/ledgerflow/app/`. The fast ones need no Android runtime.

| Guard | Test class | Protects against (audit) |
|---|---|---|
| English text outside `tr()` in messages, `Text("...")`, notifications, widget `RemoteViews`, `Toast` | `guards/ArchitectureGuardTest` | I18N-01/02 (data-layer and widget messages in English only), copy that bypasses `TranslationTest` |
| Money typed `Double`/`Float`; floating-point use growing in domain/data | `ArchitectureGuardTest` | any rounding drift; theme "numbers that disagree" |
| A function writing through 2+ DAOs without `withTransaction`; screens/receivers writing transactions or balances directly | `ArchitectureGuardTest` | DL-02, DL-04, F7 (lost updates, half-failures), theme 4 |
| ViewModel coroutines not on the crash-safe scope | `ArchitectureGuardTest` | DL-03, R-03, W-04 (a DB error crashed the app) |
| PendingIntent without `FLAG_IMMUTABLE`/`FLAG_MUTABLE`, literal or clashing request codes, one request code shared by two widgets | `ArchitectureGuardTest` | widget findings (report 13), security hardening |
| Exported component without permission or allow-list; missing `<queries>` for speech; `allowBackup` | `guards/ManifestAndSchemaGuardTest` | NAV-02, exported `WidgetBootReceiver`, SV-01 |
| Schema version bumped without exported JSON, migration, `addMigrations` entry or `MigrationChainTest` case; destructive fallback | `ManifestAndSchemaGuardTest` + `scripts/check-schema.sh` + `MigrationChainTest` | DL-16/24 class of schema drift, silent data loss on upgrade |
| Two phones, wrong clocks, offline syncs, a rejected row: must converge, nothing lost | `SyncConvergenceFuzzTest` (on top of `FakeCloud`) | S-01, S-02, S-03, S-04, S-07, DL-05 |
| Random sequences of every money operation keep `balance == opening + applied records`; net worth identical on Home, Accounts, Analytics | `MoneyInvariantPropertyTest` | theme 6 (`F6`, `AN-2`), theme 4, P-series (pending rows moving balances) |
| CI runs the same commands as `verify`; PR template and CODEOWNERS present | `guards/CiParityGuardTest` | audit REL-1 (CI gaps) |

### Baselines (the ratchet)

Some rules found old violations that the owner has not fixed yet. They are listed in
`android/app/src/test/guard-baselines/*.txt` and tolerated, but **nothing new may be added**. Rules:

- Fixing one? Delete its line from the baseline in the same PR.
- A new violation fails the test with the file, line and what to do. Fix the code. Do not add a baseline line unless a
  reviewer agrees it is unavoidable, and say why in the PR.
- `float-usage.txt` is a per-file count of `Double`/`Float` mentions outside `ui/`: it may only go down.
- Regenerate (rarely, in review): `GUARD_WRITE_BASELINE=1 bash scripts/verify.sh schema`, then read the diff.
- Rules with an empty baseline (`money-write-layer`, `pending-intents`, manifest, schema, viewmodel scope) are strict.

### Proving a guard still works

Every rule has a "planted violation" test in the same class (`...CatchesPlantedViolations`): a snippet that breaks the
rule must be reported. If you change a scanner in `guards/SourceGuards.kt`, those tests tell you whether it still sees what
it used to. To see a guard fire on real code, add a bad line (for example `Text("Hello")` in a screen) and run
`bash scripts/verify.sh schema`.

## Fixing a bug: add the test first

1. Reproduce it as a failing test. Pick the lowest layer that can show it:
   - pure logic (`domain/`): a plain JUnit test, see `FinanceMathTest`;
   - database/money (`data/local`): Robolectric + in-memory Room, see `DataLayerFixTest` and `MoneyInvariantPropertyTest`;
   - sync: `FakeCloud` + two in-memory databases, see `SyncHardeningRegressionTest`; a rule the server enforces belongs
     in `FakeCloud` too (and in `supabase/` + backend tests);
   - schema change: a `MigrationChainTest` case (`migrateFrom(n)`).
2. Fix the root cause. Keep amounts `Long` minor units; write across tables only through a `*Atomic` function.
3. Every new `tr("...")` needs its Hindi line appended at the END of `android/app/src/main/assets/i18n/hi.tsv`.
4. Name the test after the symptom ("repaymentToRemovedAccountSaysSo"), reference the finding id in a comment.
5. Run `bash scripts/verify.sh schema`, then the test class you touched, then `bash scripts/verify.sh android` before the PR.

If the bug is an instance of a pattern (a new kind of exported component, a new way of building English text), extend
the matching rule in `guards/SourceGuards.kt` and add its planted-violation case rather than just fixing the one spot.

## Known limits

The scanners are source-text rules, not a compiler: they read `LedgerViewModel`, DAOs and the manifest as text. They
will not see a literal assembled in another function and passed in, a DAO reached through a variable, or a flow that
reads two tables inside two separate `*Atomic` calls. The property tests cover behaviour the text rules cannot. The
sync fuzz and money-invariant tests use fixed seeds: a failure names the seed and step, and replays exactly.
`LedgerInvariantTest` remains the long soak (twenty-minute timeout) and is not part of the fast gate.
