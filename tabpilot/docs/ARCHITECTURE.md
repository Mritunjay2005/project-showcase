# Architecture

TabPilot is a Chrome Manifest V3 extension built with TypeScript, React 19, Vite,
and Tailwind CSS v4. It has no backend and makes no network requests. This
document explains how the pieces fit together, where data lives, and why the
code is split the way it is.

## High-level view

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

The popup and options page do not perform user-initiated writes: every mutation
goes through the service worker. The popup reads directly for display — the
current window's tab count via `chrome.tabs.query` and a saved workspace body via
the read-only `getWorkspace` helper — and UI hooks subscribe to `chrome.tabs` and
`chrome.storage` change events to refresh what is shown. Those reads and
listeners do not modify state.

One edge case: `getMeta()` seeds default metadata if `meta` is missing or has an
unknown schema version, and the popup/options pages call `getMeta()` directly. That
default-seeding write is not currently serialized with worker mutations; this is a
known hardening opportunity. For normal operation, the service worker is the
single writer.

## Source layout

| Path | Responsibility |
| --- | --- |
| `src/core/` | Pure TypeScript — no `chrome.*`, no React, no DOM. URL normalization and restorability rules, duplicate grouping and survivor selection, workspace validation and caps, models. Fully unit-tested. |
| `src/platform/` | Adapters for `chrome.tabs`, `chrome.windows` and `chrome.storage.local`, plus the typed `send()` client for messaging. UI hooks also use read-only `chrome.tabs.query` and `chrome.tabs`/`chrome.storage` change listeners for live display, and the popup footer calls `chrome.runtime.openOptionsPage()`. |
| `src/background/` | MV3 service worker: listener registration, router, async mutex, lifecycle/index repair, badge, and handlers for workspaces, duplicates and data. |
| `src/shared/` | Constants (limits, defaults, storage keys), error codes, and the message protocol with runtime validation. |
| `src/ui/` | React UI: `popup/` (Workspaces and Duplicates tabs), `options/` (settings, backup, danger zone), shared `components/`, `hooks/`, `lib/` and Tailwind styles. |
| `public/` | Static files copied verbatim by Vite: `manifest.json` (with a `0.0.0` version placeholder) and extension icons. |
| `scripts/` | Build-time and release tooling (Node ESM): version checks, dist verification, packaging, store asset generation, CWS upload/publish, release notes. |
| `tests/` | Vitest unit tests (6 files, 95 tests). |
| `e2e/` | Playwright real-browser smoke test (27 checks) against the built extension in `dist/`. |
| `store/` | Chrome Web Store listing assets and copy (`LISTING.md`, `PRIVACY.md`). |
| `docs/` | Installation, release, Chrome Web Store and architecture documentation. |

## Data model and storage

All persistent data lives in `chrome.storage.local` (10 MB quota; TabPilot refuses
writes above 8 MB and warns above 4 MB).

| Key | Value |
| --- | --- |
| `meta` | `{ schemaVersion, installedAt, settings }` |
| `ws:index` | `WorkspaceSummary[]` — lightweight list records, sorted by `updatedAt` desc |
| `ws:<uuid>` | `Workspace` — summary fields plus the full `tabs` array |

- **Index + body are written in one atomic `chrome.storage.local.set()`**, so a
  workspace can never be half-saved.
- Workspace bodies are stored under UUID keys only. `ws:index` is reserved, and
  `isWorkspaceId` rejects any id that is not a canonical UUID, so crafted import
  data cannot address `meta`, the index, or another workspace.
- Saving one workspace never rewrites the others.
- On install/update and browser startup, the worker reconciles the index with the
  stored bodies (`repairIndex`), serialized with other writes.

### Limits

| Limit | Value |
| --- | --- |
| Workspaces | 50 |
| Tabs per workspace | 500 |
| Saved URL length | 2048 characters |
| Workspace name | 60 characters |
| Tab title | 200 characters |
| Import file | 5 MB (UTF-8 bytes) |
| Storage soft / hard limit | 4 MB / 8 MB |

### Workspace tab rules

Only `http:` and `https:` URLs are saved, deduped or restored. Restricted pages
(`chrome://`, extension pages, `file://`, Chrome Web Store, etc.) are skipped on
save and reported to the user as skipped. Pinned state is preserved. Export files
use the format marker `tabpilot.workspaces` and schema version `1`.

### Duplicate detection rules

Two tabs are duplicates when their normalized URLs match:

- host is lowercased; default ports (`:80`, `:443`) are dropped;
- trailing slash and plain `#anchor` fragments are normalized away; hash routes
  (`#/`, `#!/`) are preserved;
- common tracking parameters are removed (`utm_*`, `fbclid`, `gclid`, …) and the
  remaining query parameters are sorted;
- `http` vs `https` stay distinct, and `www.` is not stripped.

For each group, the active tab is the default survivor; otherwise the first
pinned tab (when `ignorePinnedInDedupe` is enabled) or the left-most tab is
chosen. Pinned tabs still count as duplicates but are never preselected for
closing while `ignorePinnedInDedupe` is enabled. The UI keeps user checkbox
choices across automatic rescans. Closing tabs uses `chrome.tabs.remove`, and
closing the last tab of a window is skipped and reported.

## Message flow

1. UI calls `send(request)` from `src/platform/messaging.ts`.
2. `background.js` checks `sender.id === chrome.runtime.id`.
3. `parseRequest` rebuilds the request from an allow-list of types and validates
   every field (bounded arrays, safe integers, known booleans only).
4. `router.ts` dispatches to a handler; every storage mutation goes through
   `withLock()` (an async mutex in `src/background/lock.ts`).
5. Handlers return data or throw `AppError` with a stable `ErrorCode`; the router
   maps both to `{ ok: true, data }` or `{ ok: false, error }`. The message channel
   always receives a reply.

Request types: `workspace/save`, `workspace/restore`, `workspace/rename`,
`workspace/delete`, `duplicates/scan`, `duplicates/close`, `settings/update`,
`data/stats`, `data/export`, `data/import`, `data/clear`.

## Service worker lifecycle

MV3 service workers are terminated aggressively. Therefore:

- all listeners (`onInstalled`, `onStartup`, `onMessage`, tab/window events) are
  registered synchronously at module load;
- no state is cached in memory across events — settings, index and workspaces are
  read from `chrome.storage.local` on demand;
- the toolbar badge is recomputed from live tabs (`refreshBadge`), coalescing
  concurrent refreshes, so a worker restart cannot leave a stale count;
- `onInstalled` / `onStartup` seed `meta` if missing and repair index drift.

## Lazy restore

When lazy restore is enabled (default) and a workspace has more than 6 tabs,
restore opens only the first tab normally; the remaining tabs are created and
immediately discarded (`chrome.tabs.discard`) so they appear as unloaded tabs.
This avoids loading dozens of pages at once while preserving order. The behavior
can be disabled in Settings.

## Build pipeline

- **Vite** builds three entries: `popup.html`, `options.html`, and the module
  service worker (`src/background/service-worker.ts` → `dist/background.js`).
  Target is `chrome116`; modulepreload polyfill is disabled; no inline scripts.
- **Version injection:** `package.json` is the single source of truth.
  `public/manifest.json` keeps `"version": "0.0.0"` as a placeholder, and a Vite
  `closeBundle` plugin (`manifestVersionPlugin` in `vite.config.ts`) validates the
  package version and writes it into `dist/manifest.json`.
- **TypeScript:** strict typecheck via `npm run typecheck`. The project uses
  side-by-side TypeScript packages: the TS 6 API (`typescript` aliased to
  `@typescript/typescript6`) for `typescript-eslint`, and the native TS 7
  compiler (`@typescript/native` aliased to `typescript`) providing `tsc`.
- **Lint:** ESLint flat config with `@eslint/js`, `typescript-eslint`,
  `eslint-plugin-react-hooks` and `globals`. Application code forbids network
  globals and dynamic code; the service worker additionally forbids DOM and Web
  Storage globals.
- **Output layout** (`dist/`, 13 files):

```
manifest.json
background.js
popup.html
options.html
assets/popup-<hash>.js
assets/options-<hash>.js
assets/storage-<hash>.js
assets/tailwind-<hash>.js   (React vendor chunk)
assets/tailwind-<hash>.css
icons/icon16.png icon32.png icon48.png icon128.png
```

## Verification and packaging

- `npm run check:dist` (`scripts/lib/dist-check.mjs`) verifies the exact file
  layout, manifest fields, permissions, CSP, icons, HTML references, absence of
  source maps/inline code/remote URLs/network APIs, and that every emitted asset
  is referenced. The packager refuses to run if any check fails.
- `npm run package` builds `release/tabpilot-v<version>-chrome.zip` with extension
  files at the archive root (`manifest.json` first), deterministic timestamps,
  no enclosing folder, and re-reads the ZIP to compare every entry byte-for-byte
  against `dist/`. It writes `release/SHA256SUMS.txt`.
- `npm run verify` runs lint → version check → store asset check → typecheck/build
  → unit tests → dist check → real-browser E2E.
- `npm run release:prepare` runs `verify` then `package`.
