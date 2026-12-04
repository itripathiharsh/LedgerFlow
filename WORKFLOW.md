# LedgerFlow branch workflow

| Branch    | Purpose                                   | Rules |
|-----------|-------------------------------------------|-------|
| `release` | Production. What users get. Frozen at v2.2.0. | LOCKED. No direct commits. Only updated by a deliberate release. |
| `develop` | Day-to-day work and local testing.        | All new work and experiments happen here (or in feature branches off it). |
| `main`    | Update feed. The installed app falls back to `update-manifest.json` on `main`. | PROTECTED. Do NOT delete or retire. Change its manifest only when shipping a release. |

## Daily work
    git checkout develop
    # edit, run local test build, commit

## Releasing (only when satisfied with testing)
    git checkout release
    LEDGERFLOW_RELEASE=1 git merge --ff-only develop
    git tag vX.Y.Z
    LEDGERFLOW_RELEASE=1 git push origin release --tags

## The lock
Local git hooks (`.git/hooks/reference-transaction`, `pre-push`) reject any change to
`release` unless `LEDGERFLOW_RELEASE=1` is set. Hooks are local-only: for a real lock,
also enable GitHub branch protection on `release`.

## Test app vs real app
- Debug builds install as **LedgerFlow Dev** (`com.ledgerflow.app.dev`, version `x.y.z-dev`) beside the real app, with separate data.
- The Dev app never self-updates and has **sync off** (it does not use the production Supabase).
  To test sync, create a separate Supabase project and add `DEV_SUPABASE_URL`, `DEV_SUPABASE_PUBLISHABLE_KEY`
  (and optionally `DEV_RENDER_API_URL`) to `android/local.properties`.
- The installed real app updates only from the latest GitHub Release manifest, falling back to
  `update-manifest.json` on **`main`**. Do not change `main`'s manifest or publish a Release until you mean to ship.
- Known: `LedgerInvariantTest.twoPhonesAlwaysEndUpWithTheSameBooks` times out (also on v2.2.0).
