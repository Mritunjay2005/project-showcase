# Release Guide

TabPilot releases are prepared locally and published only through manual,
approval-gated workflows. Nothing in this repository publishes automatically on
push.

## Versioning

`package.json` is the single source of truth for the version.
`public/manifest.json` keeps `"version": "0.0.0"` as a placeholder; the Vite
build injects the package version into `dist/manifest.json`.

Chrome requires versions to be 1–4 dot-separated integers with no leading zeros
and each component ≤ 65535 (no `v` prefix, no prerelease tags). These rules are
enforced by `scripts/lib/version.mjs` and checked in CI and before packaging.

```bash
# Inspect and validate the current version
npm run version:check

# Bump the version (updates package.json and package-lock.json)
npm run version:bump patch        # 1.0.0 -> 1.0.1
npm run version:bump minor        # 1.0.0 -> 1.1.0
npm run version:bump major        # 1.0.0 -> 2.0.0
npm run version:bump 1.2.3        # explicit version
```

## Release checklist

1. **Start from a clean tree on `main`.** Make sure all changes for the release
   are merged and `git status` is clean.
2. **Bump the version:** `npm run version:bump minor` (or `patch`/`major`).
3. **Update `CHANGELOG.md`:** add a `## [<version>] - YYYY-MM-DD` section with the
   release notes. `scripts/release-notes.mjs` extracts this section for the GitHub
   Release body (`npm run release:notes` prints it; the workflow writes it to
   `release/RELEASE_NOTES.md`).
4. **Regenerate store assets if the UI changed:**
   `npm run build && npm run store:assets`, then visually review the PNGs in
   `store/` and commit any changes.
5. **Run full verification and packaging:**

   ```bash
   npm run release:prepare
   ```

   This runs, in order: ESLint (zero warnings), version check, store asset
   dimension check, typecheck + production build, 95 unit tests, dist security
   and completeness checks, the 27-check real-browser E2E test, and ZIP packaging
   with checksum generation and read-back verification.

6. **Review the artifacts:**
   - `dist/` — 13 production files, no source maps or development files.
   - `release/tabpilot-v<version>-chrome.zip` — extension files at the archive
     root, `manifest.json` first.
   - `release/SHA256SUMS.txt` — SHA-256 of the ZIP.
7. **Commit and tag:**

   ```bash
   git add -A
   git commit -m "Release v<version>"
   git tag -a v<version> -m "TabPilot v<version>"
   git push origin main
   git push origin v<version>
   ```

## CI

`.github/workflows/ci.yml` runs on pushes to `main`, on pull requests, and on
manual dispatch. It installs with `npm ci` on Node 22 and runs lint, version
check, store asset check, typecheck/build, unit tests, dist verification,
Playwright Chromium install + E2E, and packaging. The ZIP, checksum file and
built manifest are uploaded as a workflow artifact for review (14-day retention).

## Publishing a GitHub Release

`.github/workflows/release.yml` is **manual only** (`workflow_dispatch`):

- **Inputs**
  - `tag` (optional): existing git tag to release, e.g. `v1.0.0`. Leave empty to
    use `v<package.json version>`.
  - `publish_release` (boolean, default **false**): when false the workflow is a
    dry run — it verifies, tests, packages, generates release notes and uploads
    artifacts, but creates no release.
- **Guard rails**
  - The resolved tag must equal `v<package.json version>`.
  - The tag must exist and point at the commit the workflow runs from.
  - The `prepare` job re-runs every check and packages the ZIP; checksums are
    verified with `sha256sum -c`.
  - Release notes are extracted from `CHANGELOG.md` for that version.
- **Approval gate:** the `publish` job runs in the protected `release` GitHub
  environment. Configure required reviewers under **Settings → Environments →
  release** so publication waits for explicit approval.
- **Publishing:** with `publish_release` enabled and approval granted, the job
  creates the GitHub Release for the tag with `tabpilot-v<version>-chrome.zip`
  and `SHA256SUMS.txt` attached. It refuses to overwrite an existing release.

### First-time repository setup

The project is currently not initialized as a git repository. To use the
workflows:

1. Create a GitHub repository and push this project (`git init`, commit, add
   remote, push `main`).
2. In **Settings → Actions → General**, keep workflow permissions read-only by
   default (the workflows request only the permissions they need).
3. Create environments `release` and `chrome-web-store` under
   **Settings → Environments** and add required reviewers.
4. Add the Chrome Web Store secrets described in
   [CHROME_WEB_STORE.md](CHROME_WEB_STORE.md).

## Chrome Web Store deployment

See [CHROME_WEB_STORE.md](CHROME_WEB_STORE.md). In short: bump the version, run
`npm run release:prepare`, then either use the manual **Chrome Web Store**
workflow (dry-run by default, approval-gated, credentials from secrets) or run
`npm run cws:upload` / `npm run cws:publish` locally with credentials in a
gitignored
`.env`. Store listing copy and privacy disclosures live in `store/LISTING.md`
and `store/PRIVACY.md`.

## Release artifacts reference

| Artifact | Location | Notes |
| --- | --- | --- |
| Production extension | `dist/` | 13 files; load unpacked or package |
| Release ZIP | `release/tabpilot-v<version>-chrome.zip` | `manifest.json` at root; deterministic timestamps |
| Checksums | `release/SHA256SUMS.txt` | `sha256  filename` format |
| Release notes | `release/RELEASE_NOTES.md` | `node scripts/release-notes.mjs --output release/RELEASE_NOTES.md` |
| Store assets | `store/*.png` | Icon 128×128, 3× 1280×800 screenshots, 440×280 tile, 1400×560 marquee |

`dist/` and `release/` are gitignored; they are build outputs, not committed
files.
