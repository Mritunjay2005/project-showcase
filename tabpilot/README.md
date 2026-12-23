# TabPilot

**Save any browser window as a named workspace. Restore it in one click. Close duplicate tabs without losing the ones you need.**

TabPilot is a local-only Chrome extension (Manifest V3) for people who keep too
many tabs open. It saves a whole window as a workspace, brings it back in order,
and finds duplicate pages across every window — with no account, no backend, and
no network requests.

[![Manifest V3](https://img.shields.io/badge/Manifest-V3-4f46e5)](public/manifest.json)
[![Chrome 116+](https://img.shields.io/badge/Chrome-116%2B-4285F4)](public/manifest.json)
[![Node 22.13+](https://img.shields.io/badge/Node-22.13%2B-339933)](package.json)
[![No network](https://img.shields.io/badge/network-none-0f766e)](SECURITY.md)
[![Tests](https://img.shields.io/badge/tests-95%20unit%20%2B%2027%20E2E-16a34a)](tests)

![TabPilot — Save any window, restore it in one click](store/screenshot-1-workspaces.png)

## Why TabPilot

- **Windows become workspaces.** Save every tab in the current window under a
  name; tab order, titles and pinned state are preserved.
- **Restore where you want.** Open a workspace in a new window or append it to
  the current one. Lazy restore keeps large workspaces light.
- **Find it instantly.** Search by workspace name, saved tab title or URL, and
  expand a card to preview its tabs without loading them.
- **Clean up duplicates safely.** TabPilot groups duplicate pages across windows,
  ignores tracking parameters, and lets you choose exactly what to close.
  Pinned tabs are never preselected for closing by default.
- **Nothing leaves your device.** No accounts, analytics, ads, or network
  requests. Only `storage` and `tabs` permissions; no host permissions and no
  content scripts.

## Screenshots

| Workspaces | Duplicate tabs | Settings & privacy |
| --- | --- | --- |
| ![Workspaces view](store/screenshot-1-workspaces.png) | ![Duplicate tabs view](store/screenshot-2-duplicates.png) | ![Settings page](store/screenshot-3-settings.png) |

## Install

### From the Chrome Web Store

The store listing will be linked here once the first version is published. Until
then, use a release ZIP or build from source.

### From a release ZIP (unpacked)

1. Download `tabpilot-v1.0.0-chrome.zip` and `SHA256SUMS.txt` from the latest
   GitHub Release.
2. Verify the checksum (optional, recommended):

   ```powershell
   Get-FileHash .\tabpilot-v1.0.0-chrome.zip -Algorithm SHA256
   Get-Content .\SHA256SUMS.txt
   ```

   On macOS/Linux: `sha256sum -c SHA256SUMS.txt`.
3. Extract the ZIP to a permanent folder. `manifest.json` must be directly inside
   that folder.
4. Open `chrome://extensions`, enable **Developer mode**, click **Load unpacked**,
   and select the folder.
5. Pin TabPilot to the toolbar.

### From source

Requires **Node.js 22.13+** and **Chrome/Chromium 116+**.

```bash
npm ci
npm run build
# chrome://extensions -> Developer mode -> Load unpacked -> dist/
```

See [docs/INSTALL.md](docs/INSTALL.md) for update instructions, preserving data
across unpacked updates, and the full command reference.

## Use it

| Task | How |
| --- | --- |
| Save a window | Popup → **Save window** → name it → **Save**. Restricted pages are skipped and reported. |
| Search | Type part of a workspace name, saved tab title, or URL. Clear the box to show all. |
| Preview tabs | Click the chevron on a workspace card; saved tabs load on demand. |
| Restore | **Restore** opens a new window. The add-to-window icon appends to the current window. |
| Rename / delete | Pencil icon → edit inline → **Save**; trash icon → confirm. |
| Find duplicates | Popup → **Duplicates**. The toolbar badge shows how many redundant tabs can be closed. |
| Close duplicates | Uncheck tabs you want to keep, click **Close selected (N)** → confirm. Closing the last tab of a window is skipped and reported. |
| Backup | Settings → **Export workspaces** downloads JSON; **Import from file…** validates and replaces after confirmation. |
| Clear data | Settings → **Delete all TabPilot data** → confirm. |

Lazy restore is enabled by default for workspaces with more than 6 tabs: only the
first tab loads, and the rest are discarded until clicked. Disable it in Settings.

## How it works

```mermaid
flowchart TB
  subgraph UI["Extension UI (React)"]
    Popup["popup.html<br/>Workspaces · Duplicates"]
    Options["options.html<br/>Settings · Backup · Delete"]
    Hooks["UI hooks<br/>live reads + event listeners"]
  end

  subgraph SW["MV3 Service Worker (background.js)"]
    Listener["runtime.onMessage<br/>sender.id check"]
    Parser["parseRequest()<br/>rebuild + validate"]
    Router["router.ts<br/>handlers + withLock() mutex"]
    Core["core/<br/>URL rules · dedupe · workspace rules"]
    Badge["badge.ts<br/>coalesced recompute"]
    Lifecycle["lifecycle.ts<br/>seed meta · repairIndex"]
  end

  subgraph Platform["platform/ adapters"]
    Storage["storage.ts"]
    Tabs["tabs.ts"]
    Messaging["messaging.ts<br/>typed send()"]
  end

  subgraph Chrome["Chrome APIs"]
    LocalStorage[("chrome.storage.local<br/>meta · ws:index · ws:uuid")]
    TabsAPI["chrome.tabs / chrome.windows"]
    ActionAPI["chrome.action badge"]
  end

  Popup --> Messaging
  Options --> Messaging
  Messaging -->|"chrome.runtime.sendMessage"| Listener
  Listener --> Parser --> Router
  Router --> Core
  Router --> Storage
  Router --> Tabs
  Router --> Badge
  Lifecycle --> Storage
  Storage <--> LocalStorage
  Tabs <--> TabsAPI
  Badge --> Tabs
  Badge --> ActionAPI
  Hooks --> Storage
  Popup -.-> Hooks
  Options -.-> Hooks
  LocalStorage -.->|"storage.onChanged"| Hooks
  TabsAPI -.->|"tabs / windows events"| Badge
  TabsAPI -.->|"tab events"| Hooks
```

GitHub renders `mermaid` code blocks natively, so this architecture diagram appears directly in the README once pushed.

- **`src/core/`** — pure TypeScript: URL normalization/restorability, duplicate
  grouping and survivor selection, workspace validation and limits. Fully
  unit-tested, no `chrome.*`, no React.
- **`src/platform/`** — adapters for `chrome.tabs`, `chrome.windows` and
  `chrome.storage.local`, plus the typed messaging client. UI hooks use
  read-only `chrome.tabs.query` and change listeners for live display; all
  user-initiated mutations go through the worker.
- **`src/background/`** — the MV3 service worker: synchronous listener
  registration, request validation, async mutex, lifecycle/index repair, badge
  refresh, and handlers for workspaces, duplicates and data.
- **`src/ui/`** — the React popup (Workspaces / Duplicates) and options page.
- **No content scripts and no host permissions** — TabPilot never reads or
  modifies page content.

Storage layout: `meta` (settings/schema), `ws:index` (summaries), `ws:<uuid>`
(workspace bodies). Index and body are written in one atomic
`chrome.storage.local.set()`; workspace ids must be canonical UUIDs so imported
data cannot address reserved keys.

Dedupe rules: lowercased host, default ports dropped, trailing slash normalized,
common tracking parameters (`utm_*`, `fbclid`, `gclid`, …) removed and remaining
query params sorted, plain `#anchors` dropped while hash routes (`#/`, `#!/`) are
kept. `http` and `https` stay distinct; `www.` is not stripped. Only `http(s)`
URLs are saved, deduped or restored.

Limits: 50 workspaces, 500 tabs per workspace, 5 MB import, writes refused above
8 MB of the 10 MB local quota.

For a deeper walkthrough — data model, message protocol, service worker
lifecycle, lazy restore, build pipeline and verification — see
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## Privacy and security

TabPilot is designed to need as little trust as possible:

- **No network access.** The shipped JavaScript is scanned by `npm run check:dist`
  (and by packaging, which refuses to run without it) for `fetch`,
  `XMLHttpRequest`, `WebSocket`, `EventSource`, `sendBeacon`, `importScripts`,
  `eval`, `new Function` and unexpected URL literals. Any match fails
  verification and packaging.
- **Least privilege.** Exactly two permissions: `storage` and `tabs`. No host
  permissions, no content scripts, no `web_accessible_resources`, no external
  messaging. Incognito is disabled.
- **Hardened pages.** An explicit MV3 CSP (`script-src 'self'; object-src 'self'`),
  no inline scripts/styles/event handlers, and no remote resources.
- **Validated boundaries.** The worker accepts messages only from its own
  extension ID and rebuilds every request through `parseRequest`. Imports are
  size-limited, URL-filtered, id-validated and written atomically.
- **Local data at rest.** `chrome.storage.local` is not encrypted; saved URLs are
  visible to anyone with access to the browser profile.

Read [SECURITY.md](SECURITY.md) for the full model and private vulnerability
reporting, and [store/PRIVACY.md](store/PRIVACY.md) for the user-facing policy.

## Development

```bash
npm ci
npm run dev         # rebuild dist/ on change (reload the extension card)
npm run typecheck   # strict TypeScript, no emit
npm run lint        # ESLint, zero warnings allowed
npm test            # 95 unit tests (Vitest)
npm run e2e         # 27-check real-browser test (Playwright Chromium)
npm run verify      # lint + version + store assets + build + tests + dist + e2e
```

`npm run e2e` launches Chromium with a temporary profile and the built extension
loaded, then drives the real popup and options pages. It covers saving,
searching, renaming, expanding, duplicate selection across rescans, closing via
the confirm dialog, restoring into new/current windows, settings and badge
updates, export/import (including malformed input and forged ids), delete-all,
lazy restore, persistence across a full browser restart, badge recomputation by
the new service worker, and fails on any popup/options console error.

Branded Chrome blocks `--load-extension`, so the test uses Playwright's bundled
Chromium. Install it once with `npx playwright install chromium`; set
`CHROME_PATH` to use another Chromium build, or `HEADED=1` to watch the run.

### Project layout

```text
src/core/        pure rules (URLs, duplicates, workspaces)
src/platform/    chrome.tabs / windows / storage adapters + messaging client
src/background/  MV3 service worker, router, mutex, badge, handlers
src/shared/      constants, errors, typed request protocol
src/ui/          popup, options page, shared components/hooks
public/          manifest.json (version placeholder) + extension icons
tests/           Vitest unit tests
e2e/             Playwright smoke test
scripts/         version, dist check, packaging, store assets, CWS CLI
store/           Chrome Web Store assets and listing/privacy copy
docs/            architecture, install, release and CWS guides
```

### Tooling notes

- Vite builds `popup.html`, `options.html` and the module service worker into
  `dist/` for Chrome 116+, with no inline code and no source maps.
- `package.json` is the single source of truth for the version;
  `public/manifest.json` keeps `0.0.0` and the build injects the real version
  into `dist/manifest.json`.
- TypeScript runs side-by-side: the TS 6 API package feeds `typescript-eslint`,
  while `@typescript/native` (TS 7) provides the `tsc` binary.
- ESLint uses a flat config with `typescript-eslint`, React Hooks rules, and
  scope-specific globals: no network APIs anywhere in app code, and no DOM/Web
  Storage globals in the service worker.

## CI, release and store deployment

| Workflow | Trigger | What it does |
| --- | --- | --- |
| **CI** (`.github/workflows/ci.yml`) | push to `main`, PRs, manual | `npm ci` → lint → version check → store asset check → build → unit tests → dist check → Playwright E2E → package ZIP; uploads the ZIP/checksum as an artifact. |
| **Release** (`.github/workflows/release.yml`) | manual, dry-run by default | Validates the tag against `package.json`, runs the full suite, packages, verifies checksums, generates release notes from `CHANGELOG.md`; creates a GitHub Release only when `publish_release` is enabled and the protected `release` environment approves. |
| **Chrome Web Store** (`.github/workflows/chrome-web-store.yml`) | manual, dry-run by default | Verifies and packages; `upload` sends a draft, `publish` submits for review. Both require approval in the protected `chrome-web-store` environment and `CWS_*` secrets. |

Nothing publishes automatically. Credentials are read only from environment
variables or GitHub secrets, and `.env`, keys, credential JSON and token caches
are gitignored.

### Versioning and packaging

```bash
npm run version:check                  # validate package/lock/manifest consistency
npm run version:bump minor             # update package.json + package-lock.json
npm run release:prepare                # verify everything, then package
```

`npm run release:prepare` produces:

- `dist/` — 13 production files (manifest, worker, two pages, hashed JS/CSS,
  four icons), verified for layout, permissions, CSP, icons, HTML references and
  absence of source maps, inline code, remote URLs and network APIs.
- `release/tabpilot-v<version>-chrome.zip` — extension files at the archive root
  (`manifest.json` first), deterministic timestamps, no enclosing folder, with
  every entry re-read and compared byte-for-byte after writing.
- `release/SHA256SUMS.txt` — SHA-256 checksum of the ZIP.

For the complete step-by-step process, see [docs/RELEASE.md](docs/RELEASE.md).
For store listing copy, permission justifications, privacy disclosures and OAuth
setup, see [store/LISTING.md](store/LISTING.md),
[store/PRIVACY.md](store/PRIVACY.md) and
[docs/CHROME_WEB_STORE.md](docs/CHROME_WEB_STORE.md).

### Store assets

```bash
npm run build
npm run store:assets   # screenshots from the real extension + promo tiles
npm run check:store    # verify dimensions and presence
```

Generated into `store/`: 128×128 icon, three 1280×800 screenshots, 440×280 promo
tile and 1400×560 marquee.

## Known limitations

- Chrome pages (`chrome://`, extension pages, `file://`, Chrome Web Store, etc.)
  cannot be restored and are skipped when saving.
- `chrome.storage.local` is not encrypted at rest; saved URLs are visible to
  anyone with access to the browser profile.
- TabPilot is disabled in Incognito (`"incognito": "not_allowed"`).
- Tab groups, scheduled snapshots and cross-device sync are intentionally out of
  scope for 1.0.
- Unpacked installs derive their extension ID from the folder path; keep the path
  stable or export/import workspaces when moving to a new folder.

## Documentation

- [Installation and updates](docs/INSTALL.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Release guide](docs/RELEASE.md)
- [Chrome Web Store deployment](docs/CHROME_WEB_STORE.md)
- [Security policy](SECURITY.md)
- [Changelog](CHANGELOG.md)
