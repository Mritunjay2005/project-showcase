# Phase 3 — Technical Architecture: SOET Connect

Status: Architecture baseline for implementation (no application code yet).
Inputs: `docs/batch-1-analysis-and-plan.md`, `docs/phase-2-website-inspection.md`.
Platform: Kotlin · Jetpack Compose (Material 3) · Android WebView · Room · WorkManager · OkHttp · app-private storage · optional Go core (disabled by default).

This document refines and supersedes earlier sketches where it differs (status names, staging flow, origin/import support, schema fields, resolver interfaces).

---

## 0. Scope and Constraints That Shape Every Decision

**Hard constraints**

1. The website (`https://soet.ac.in/`), its backend (`https://api.soet.ac.in/`) and the website team are **unchanged**. No new APIs, no injected website scripts, no DOM scraping, no website-team dependency.
2. The app has **no account system of its own**. Website login, registration, approval, roles, Google sign-in and sessions remain entirely the website's behaviour inside the WebView.
3. No credentials, passwords, cookies or JWT tokens are read, stored, logged or transmitted by native code.
4. No Firebase, cloud backend, analytics, crash SDK, ads or remote sync. All user documents and history live on-device in app-private storage.
5. Document downloads rely only on standard browser mechanics (navigation, DownloadListener, standard HTTP responses) and Google's public Drive file-link format already present in the site's static syllabus data.

**Phase 2 facts the architecture must respect**

| Fact (verified 2026-12-24) | Architectural consequence |
|---|---|
| `http://soet.ac.in` and `https://www.soet.ac.in` serve 200 instead of redirecting; no HSTS | WebView and downloader enforce HTTPS + canonical host themselves |
| Every route, including unknown paths and `/api/*` on the site host, returns the 200 SPA shell | HTTP status cannot indicate auth state or even page existence; never treat 200 as "logged in" |
| Portal pages are gated client-side and API-side; unauthenticated API calls return `401 {"error":"Unauthorized: Missing token"}` | No native auth checks; WebView shows the site as-is |
| Public files are Google Drive `/file/d/<id>/view` links (21 unique IDs, all PDFs); direct host `drive.usercontent.google.com` returns `application/octet-stream` with `Content-Disposition` filename | Pure resolver converts Drive links to direct endpoint; filename/MIME come from headers + magic bytes, not `Content-Type` |
| Announcement attachments are currently always empty; site resolves relative attachment URLs against `api.soet.ac.in` | Attachment path must be supported but cannot be runtime-tested with live data yet |
| API can cold-start/timeout occasionally | Downloads and any network call need retry/backoff and clear transient error mapping |
| `www.codedcode.tech/society` is an infinite 301 loop | External links need bounded handling and graceful failure |
| No files served from `soet.ac.in` host itself; no `<a download>` usage | Native download pipeline is shared by Drive links, DownloadListener events, `data:`/`blob:`, imports |

**In scope (v1):** WebView shell, website-auth reuse, navigation/external-link policy, native downloads, private storage, categorization, download + page history, imported documents, offline PDF/image viewing, Android share/open-with, Room database, optional Go core seam, unit tests/build verification.

**Out of scope (v1):** native re-implementation of portal dashboards/chat/ID card/notices feed, background sync, website scraping, offline caching of website pages, cloud backup of documents, PDF text search, editing documents.

---

## 1. Architectural Overview

### 1.1 Principles

1. **Website owns identity; app owns documents.** Browser concerns stay in WebView; document concerns stay in native code.
2. **Single source of truth:** Room owns metadata/history; `filesDir/documents/` owns content; DataStore owns settings. Compose observes Room `Flow`s only.
3. **Unidirectional data flow:** Compose event → ViewModel intent → UseCase/Repository → Room/Storage/WorkManager → `Flow` back to UI.
4. **Pure logic is Android-free.** URL classification, Drive resolution, filename/disposition handling, MIME/magic detection, category heuristics and validation live in `domain.logic` with no `android.*` imports. This makes them unit-testable and defines a clean seam for an optional Go implementation.
5. **Fail visibly and safely.** Every failure maps to a typed error code and a readable message; retry is offered only when it can succeed. Untrusted files are never executed or loaded into WebView.
6. **Files are finalized atomically.** A document only enters the database after its complete, validated bytes are on disk; interrupted transfers never become documents.

### 1.2 Component diagram

```
┌────────────────────────────── MainActivity (single activity, Compose) ──────────────────────────────┐
│  Bottom nav: Website | Library | History | Settings          pushed: DocumentViewer / Import flow  │
│                                                                                                    │
│  WebsiteScreen ── AndroidView ──► WebViewOwner (retained WebView instance)                         │
│        │                               │ WebViewClient / WebChromeClient / DownloadListener        │
│        │                               │ scoped WebMessageListener (blob: on soet.ac.in only)      │
│        ▼                               ▼                                                           │
│  WebsiteViewModel ◄── events ── LinkPolicy (pure) ── DownloadResolver (pure) ── DownloadCoordinator│
│        │                                                                                │          │
│  LibraryViewModel / HistoryViewModel / SettingsViewModel                               │          │
└────────┬───────────────────────────────────┬────────────────────────────────────────────┼──────────┘
         │ Flow                              │ intents                                    │ enqueue
         ▼                                   ▼                                            ▼
  Repository layer: DocumentRepository, DownloadRepository/HistoryRepository,        WorkManager
  PageVisitRepository, SettingsRepository, ImportManager                             (DownloadWorker)
         │                    │                                                            │
         ▼                    ▼                                                            ▼
   Room AppDatabase     DocumentStore (filesDir/documents, staging, atomic rename,    OkHttp + WebView
   (metadata/history)    SHA-256, free-space, orphan sweep)                            cookies (soet hosts)
         │                    │
         └─────────── FileProvider ◄── Viewer (PdfRenderer / Image) ◄── share/open-with
```

### 1.3 Module strategy

Single Gradle module `:app` for v1 (simplicity, no premature modularization). Packages are designed so that later extraction into `:core-domain` / `:feature-library` is mechanical:

- `domain.logic` and `domain.model` stay free of `android.*` and of Compose/Room annotations (Room entities live in `data.db` and map to domain models).
- Optional Go core would be an additional module (see §13), never entangled with UI.

### 1.4 Package layout

```
in.ac.soet.connect
├── SoetConnectApp.kt, AppContainer.kt, MainActivity.kt
├── ui.theme/                     Material3 color scheme, typography, shapes
├── ui.navigation/                RootScaffold, BottomDestination, nav routes, back handling
├── ui.web/                       WebsiteScreen, WebViewOwner, WebViewFactory, SoetWebViewClient,
│                                 SoetWebChromeClient, SoetDownloadListener, BlobBridge, LinkPolicyUi
├── ui.library/                   LibraryScreen, DocumentCard, DocumentDetailsSheet, ImportButton,
│                                 DocumentViewerScreen, PdfPageSource/PdfRendererController, ImageViewer
├── ui.history/                   HistoryScreen (Downloads / Pages tabs), DownloadAttemptRow, PageVisitRow
├── ui.settings/                  SettingsScreen, StorageSummary
├── ui.common/                    reusable composables, error/empty states, formatting helpers
├── domain.model/                 Document, DocumentOrigin, DocumentCategory, DownloadRecord, DownloadStatus,
│                                 DownloadErrorCode, PageVisit, ResolvedRequest, ResolvedLink, LinkKind,
│                                 LinkDecision, ImportResult, TransferProgress
├── domain.logic/                 LinkPolicy, DownloadResolver, DriveResolver, RelativeUrlResolver,
│                                 DataUrlDecoder, FileNames, ContentDispositionParser, MimeTypes, MagicBytes,
│                                 CategoryClassifier, UrlRedactor, SizeLimitPolicy
├── domain.usecase/               StartDownloadUseCase, ImportDocumentsUseCase, DeleteDocumentUseCase,
│                                 RetryDownloadUseCase, ShareDocumentUseCase (intent built in ui layer)
├── data.db/                      AppDatabase, entities, DAOs, converters, DatabaseSeed/reconciliation helpers
├── data.repository/              DocumentRepository, DownloadRepository, HistoryRepository, SettingsRepository
├── data.download/                DownloadCoordinator, DownloadWorker, HttpFileDownloader, DriveInterstitialHandler,
│                                 DownloadNotifier, DownloadEngineErrors
├── data.storage/                 DocumentStore, StoragePaths, ThumbnailCache (optional), FreeSpace
├── data.imports/                 ImportManager, DocumentMetaReader (ContentResolver query)
└── util/                         Android helpers: network observer, file provider helper, intent builders, constants
```

Unit tests live in `app/src/test/...` mirroring `domain.logic`, with table-driven fixtures (`test/resources/fixtures/*.json`) usable as cross-language conformance vectors for any future Go port.

### 1.5 Concurrency and threading model

| Work | Dispatcher / mechanism |
|---|---|
| WebView creation, navigation, settings | Main thread only (WebView requirement) |
| Compose state collection | Lifecycle-aware `collectAsStateWithLifecycle` |
| Room queries | Room coroutine support (`Dispatchers.IO` internally, flows on `ArchTaskExecutor`) |
| File hashing, copy, rename, delete, SHA-256 | `Dispatchers.IO` via `DocumentStore` with `withContext`; never main thread |
| Download transfers | `DownloadWorker` (CoroutineWorker) on default background dispatcher; OkHttp blocking calls inside `withContext(Dispatchers.IO)` |
| Blob chunk assembly | WebView `addJavascriptInterface`/WebMessage callback on a background handler; native writes serialized per request |
| PDF rendering | Dedicated single-thread dispatcher + `Mutex`; `PdfRenderer` and `PdfRenderer.Page` are not thread-safe |
| Image decode | `Dispatchers.Default`/IO with `BitmapFactory` bounds pre-read |

Long-lived work is owned by ViewModels (retained state) or WorkManager (process-death-safe downloads); no static mutable singletons except `AppContainer` held by `Application`.

### 1.6 Manual dependency injection (`AppContainer`)

Created lazily in `SoetConnectApp`:

- `settingsRepository` (DataStore/SharedPreferences)
- `database` (Room) + DAOs
- `documentStore` (filesystem paths from `applicationContext.filesDir`)
- `httpFileDownloader` (OkHttpClient singleton with timeouts, redirects, connection pool)
- `downloadCoordinator` (needs `WorkManager`, DAOs, store, resolver, settings, notifier)
- `importManager`, use cases, repositories.

ViewModels obtain dependencies through a `ViewModelProvider.Factory` reading `AppContainer`. No service locator lookups inside domain logic.

---

## 2. WebView Integration

### 2.1 Ownership and lifecycle

- **One WebView instance per app process**, created lazily by `WebViewOwner`, a ViewModel scoped to `MainActivity` (or retained holder in `AppContainer` with application context). It is **never recreated** on tab switches or rotation.
- Construction uses `applicationContext` wrapped where needed (`MutableContextWrapper`) so the WebView does not leak the Activity. No Activity-only APIs are required by the site; file chooser and permissions are handled by the host Compose screen via registered `ActivityResultLauncher`s.
- `AndroidView(factory = { webViewOwner.attach(context) }, onRelease = { webViewOwner.detach(...) })`: when the Website tab leaves composition the WebView is **removed from its parent** (`(parent as? ViewGroup)?.removeView(webView)`) but kept alive. On return it is re-added. JavaScript timers are not paused by detaching; actual `onPause`/`onResume` of the Activity drive `WebView.onPause()/onResume()` and `pauseTimers()/resumeTimers()` minimally (do not pause timers while a download/blob capture is running).
- Manifest: `MainActivity` declares `android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden"` to avoid Activity recreation on rotation/resize; theme changes still recreate the Activity but the retained WebView survives in the ViewModel (re-attached to the new composition). `onDestroy` of the Activity is not `isFinishing` → keep WebView; on `isFinishing` → `destroy()` through ViewModel `onCleared`.
- URL/title/state restoration: WebView's own back-forward list is the single history. `WebView.saveState`/`restoreState` are only a fallback for process death; after process death the WebView starts at the saved last URL (reload) and the portal may ask for login again — this is website behaviour, not worked around.
- Render-process crash: `onRenderProcessGone` → destroy old WebView, create a fresh one, reload last committed URL once, show a small "Page reloaded" message. Guard against crash loops (max one automatic recovery).

### 2.2 WebSettings

```kotlin
javaScriptEnabled = true
domStorageEnabled = true               // SPA stores state; website relies on it
databaseEnabled = true                 // legacy compatibility, harmless
useWideViewPort = true
loadWithOverviewMode = true
builtInZoomControls = false            // responsive site; native viewer handles document zoom
displayZoomControls = false
allowFileAccess = false
allowContentAccess = false
allowFileAccessFromFileURLs = false
allowUniversalAccessFromFileURLs = false
javaScriptCanOpenWindowsAutomatically = false
mediaPlaybackRequiresUserGesture = true
mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
setSupportMultipleWindows(false)       // handle target=_blank ourselves via LinkPolicy
cacheMode = WebSettings.LOAD_DEFAULT  // no custom offline cache of website pages
```

- `setSafeBrowsingEnabled(true)` (no-op on old WebViews, guarded).
- **User agent:** keep the default WebView user agent unchanged. It is already a standard mobile WebView UA; appending an app token risks changing Google sign-in/reCAPTCHA/Turnstile behaviour for no benefit. (Diagnostic info goes in HTTP headers only on native download requests if ever needed, not on WebView traffic.)
- `setWebContentsDebuggingEnabled(BuildConfig.DEBUG)` only.
- **No `shouldInterceptRequest` override.** Native code must not intercept, inspect or alter website traffic; cookies, XHR `withCredentials` and API calls behave as in the stock browser.
- Cookies: use the default persistent `CookieManager`; `setAcceptThirdPartyCookies(webView, true)` so Google sign-in iframes and cross-site scripts can function if permitted by Google; `flush()` on `onStop` and after auth navigation finishes. No custom cookie injection into the WebView (downloads only read cookies, see §5.4).
- Manifest: `android:usesCleartextTraffic="false"`; WebView client rejects non-HTTPS top-level/document loads.

### 2.3 `WebViewClient`

| Callback | Behaviour |
|---|---|
| `shouldOverrideUrlLoading(view, request)` | Runs `LinkPolicy.decide(url, isMainFrame, isUserGesture, downloadHint = resolver.looksLikeDownload(url))`. Only `LOAD_IN_WEBVIEW` returns `false`. All other decisions return `true` and dispatch to native handling. |
| `shouldOverrideUrlLoading(view, url)` (legacy, if minSdk fallback needs it) | Delegates to the same policy; modern signature is used on API 26+ via WebResourceRequest. |
| `onPageStarted` | Update progress, reset error state, hide stale site error. |
| `onPageFinished` | Commit title/URL to `WebsiteViewModel`; record page visit (§9.3) only for main-frame `soet.ac.in` pages; flush cookies on auth-related paths (`/login`, `/register`, `/auth` not visible natively — only path check on page URL). |
| `onReceivedError` | If `request.isForMainFrame` and error is not subresource: show native error state with Retry / Open in browser. Subresource errors ignored. |
| `onReceivedHttpError` | Only main-frame; note that the site returns 200 shells and 404 for missing assets (`/favicon.ico`), so 404 main-frame is shown as site's own response where HTML exists; only blank/error codes trigger native error state. |
| `onReceivedSslError` | `handler.cancel()` always; show security error state. Never `proceed()`. |
| `onSafeBrowsingHit` | Do not proceed; show warning state, allow user to go back. |
| `doUpdateVisitedHistory` | No native page-visit recording here (it fires for reloads/redirects); use `onPageFinished` with dedupe. |
| `onRenderProcessGone` | Recovery once as in §2.1. |

Auth redirects and subframe loads (Google Identity Services, Turnstile challenge, map iframe) are **not** routed to external handlers: `isMainFrame == false` stays in WebView if HTTPS. Only main-frame navigation is subject to the external/download decision.

### 2.4 `WebChromeClient`

| Callback | Behaviour |
|---|---|
| `onShowFileChooser` | `onShowFileChooser` is essential for portal upload inputs. Inspect `fileChooserParams.acceptTypes` / `mode`; launch `ActivityResultContracts.OpenDocument` (or `OpenMultipleDocuments` when `MODE_OPEN_MULTIPLE`) using `Intent.EXTRA_MIME_TYPES` / `Intent.EXTRA_ALLOW_MULTIPLE`, defaulting to `*/*` if accept types are empty; deliver the resulting `Uri`s to the single `ValueCallback<Array<Uri>>` exactly once. Cancellation delivers `null`. Reject a new request while one is in flight (deliver `null` to the new or keep single queue; simplest: remember pending callback and cancel previous). MIME filtering honours site inputs (`image/jpeg,image/png,image/gif`, `.pdf`), but `accept` is a filter hint; do not block the user from picking a file the site allows. Selected content is read by the website's own JS via Chromium's content access, not by native code. |
| `onCreateWindow` | Not used (`setSupportMultipleWindows(false)`); `target="_blank"` links reach `shouldOverrideUrlLoading` on the main frame. |
| `onProgressChanged` | 0..100 → thin native progress indicator. |
| `onReceivedTitle` | Title source for toolbar (site SPA also sets titles). |
| `onJsAlert/Confirm/Prompt` | Use default WebChromeClient dialogs or minimal Material wrappers; never suppress silently. |
| `onPermissionRequest` | Deny all (site does not need camera/mic/location). |
| `onConsoleMessage` | Log only in debug builds, truncate, never log full URLs with query strings. |
| `onGeolocationPermissionsShowPrompt` | Deny. |

`onShowFileChooser` results use temporary URI grants; nothing is persisted natively for website uploads.

### 2.5 Download listening

`SoetDownloadListener` on the WebView receives `DownloadListener` calls (URL, userAgent, contentDisposition, mimetype, contentLength):

1. **Ignore** URLs the link policy already routed natively (short-lived in-memory set/`recentlyRoutedUrls`, keyed by URL, TTL ~2 s) to prevent double start.
2. Classify via `DownloadResolver`:
   - `http(s)` → standard native download request.
   - `data:` → decode natively (bounded, §5.3).
   - `blob:` → capture through scoped bridge (§2.6), only if page origin is allowed.
   - `content:` / `file:` / anything else → reject with message; WebView never exposes such files to the site (file access disabled).
3. Build a `DownloadRequest(sourceUrl, mimeHint, contentDispositionHint, contentLengthHint, sourcePageUrl, sourcePageTitle, userAgent, origin = DOWNLOAD)` and hand it to `DownloadCoordinator`. Never navigate the WebView to the download URL.

The listener also fires for anchors with `download` and for responses with `Content-Disposition: attachment`; both take the same path. `contentLengthHint` < 0 means unknown.

### 2.6 `blob:` capture bridge (narrow, origin-scoped)

`blob:` URLs only exist inside the page that created them. Capture runs **only when a DownloadListener event for a `blob:` URL arrives**, not as a permanent page hook:

1. Check `WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)` and that the current page URL host is `soet.ac.in` or `www.soet.ac.in` (otherwise show "This download isn't supported here").
2. Register once per WebView: `WebViewCompat.addWebMessageListener(webView, "soetNativeBridge", setOf("https://soet.ac.in", "https://www.soet.ac.in"), listener)`. The allowed-origin rules restrict which document may call the bridge.
3. On a blob download, call `webView.evaluateJavascript` with a small self-contained function that `fetch(blobUrl)` → `Blob` → reads `arrayBuffer` in slices (e.g. 512 KB) → base64 → `window.soetNativeBridge.postMessage(JSON.stringify({id, seq, data}))`, then a final `{id, done:true}`. Only one capture at a time; size cap from settings/constants (e.g. 100 MB) aborts with a message.
4. Native listener validates origin, request id, sequence order and max size, writes chunks sequentially into a staging `.part` file on an IO thread (each message acknowledged on completion before the next chunk is requested; page script waits for `ack` via a second `evaluateJavascript` or a polling promise in the bridge). Simpler and robust: page script chunks, native sends `window.__soetAck(id, seq)` via `evaluateJavascript`. Implementation detail to be finalized in Batch 4; protocol is internal and versioned.
5. On `done`, native finalizes using the same path as HTTP downloads (name from `blob.type` + filename hint if page supplies one; otherwise `download-<timestamp>` + extension from MIME). On failure/abort, staging file deleted.
6. The bridge exposes no website data to native code and accepts only blob bytes for a user-initiated download. No other JS interface is added to the WebView.

---

## 3. Existing Website Authentication

### 3.1 Division of responsibility

| Concern | Owner |
|---|---|
| Login UI, tabs, Google button, registration links, password-reset help text | Website in WebView (untouched) |
| Login/registration API calls, `withCredentials`, in-memory JWT, refresh via `/api/auth/me`, role/approval guards, redirects to dashboards/`/awaiting-approval`/`/unauthorized` | Website JS inside WebView |
| Cookies and WebView storage | Android WebView persistent cookie jar / site data directory |
| Native app | Provides browser capabilities (JS, DOM storage, persistent cookies, file chooser, HTTPS, popups handled inline) and **nothing else** |

Native code **does not**:

- render a separate login form or hold email/password/token fields;
- inject scripts into login/registration forms;
- intercept `/api/auth/*` requests or read request/response bodies;
- read cookies to determine login state, call `/api/auth/me` natively, or replicate Bearer headers;
- copy localStorage/sessionStorage/IndexedDB out of the WebView;
- modify the WebView user agent to influence Google sign-in;
- store a "logged in" flag in Room/DataStore.

Consequently there is no native logout; the app offers **Clear browsing data** (cookies, DOM storage, cache) in Settings with a warning that it signs the user out of the portal, plus the website's own logout button inside the WebView. `allowBackup=false` keeps WebView data out of backups.

### 3.2 Session behaviour

- The SPA keeps its JWT **only in React memory** and relies on `withCredentials` cookies for `/api/auth/me` on boot (Phase 2). Therefore a **full page reload or process death may end the session** depending on server cookie lifetime — this is website-defined. The architecture keeps the WebView alive across tab switches and rotation (§2.1) to minimize reloads, and does not attempt to preserve the JWT.
- Cookies for `soet.ac.in`, `www.soet.ac.in` and `api.soet.ac.in` are same-site (registrable domain `soet.ac.in`), so portal XHRs carry cookies naturally. `setAcceptThirdPartyCookies(true)` preserves whatever the site expects for Google scripts.
- Canonical origin: all in-app navigation starts at `https://soet.ac.in/`. If a redirect lands on `https://www.soet.ac.in/...`, it stays in the WebView (the site serves both) so cookie scope is not broken by native intervention.
- If the server expires a session or returns 401, the website itself clears state and redirects to `/login`; native code does nothing and shows no stale "logged in" UI (there is none).
- Public downloads never need the session beyond optional cookies; if an authenticated-only attachment fails with 401/403, see §5.4.

### 3.3 Google sign-in risk

The student login tab uses Google Identity Services (`accounts.google.com/gsi/client`). Google commonly blocks OAuth in embedded WebViews with `disallowed_useragent`. There is **no compliant workaround** and none will be built (no UA spoofing, no token extraction, no Custom Tab session transfer). The design:

- WebView attempts the page normally; third-party cookies and JS are enabled so it works if Google permits the WebView.
- If Google refuses, the page shows Google's own error; our login-related UI (not the website) never blocks the user. Email/password login continues to work and the site's "Forgot your password?" instructions remain visible.
- Settings/Website "Open in browser" opens `https://soet.ac.in/login` in the user's browser as an explicit escape hatch; the user can also download documents from the website in that browser. No silent fallback or automatic hand-off.
- The "System WebView" updater status is out of app control; the app relies on the device's current WebView.

### 3.4 Registration, approval, roles

All role flows (`/register/student|teacher|hod|alumni`, `/awaiting-approval`, `/unauthorized`, dashboards) are website routes. Native code only sees them as in-WebView URLs and records page visits for `soet.ac.in` (subject to redaction rules). Nothing native enumerates roles or checks approval status.

### 3.5 Uploads inside the portal

The website's own file inputs work through the WebView file chooser (§2.4). Files selected by the user are streamed by Chromium directly to the website; native code does not copy, store or log them. The portal's chat/portfolio/profile uploads are therefore fully functional without adding them to the native Library.

---

## 4. Navigation and External Links

### 4.1 Link policy (pure Kotlin, `domain.logic.LinkPolicy`)

Input: `url: String`, `isMainFrame: Boolean`, `isUserGesture: Boolean`, `currentPageUrl: String?`, `downloadHint: Boolean` (from `DownloadResolver.looksLikeDownload(url)`), optional `scheme`.

Output: sealed `LinkDecision`:

- `LoadInWebView`
- `StartNativeDownload(hint: DownloadKind)` where `DownloadKind.HTTP`, `DATA`, `BLOB`
- `OpenExternal(uri: String, preferCustomTab: Boolean)`
- `LaunchSystemIntent(uri: String)` for `tel:`, `mailto:`, `sms:`, `whatsapp:`-style or configured app schemes
- `Block(reason: BlockReason)` (insecure HTTP, unsupported scheme, malformed URL, download from untrusted origin for blob)

Rules are ordered, first match wins:

| # | Condition | Decision |
|---|---|---|
| 1 | Not a URL or scheme missing/unsupported | `Block(MALFORMED)` |
| 2 | `isMainFrame == false` | `LoadInWebView` for HTTPS only; otherwise block (subframes never trigger external apps; auth iframes like `accounts.google.com`, Turnstile and map iframes pass as HTTPS). **Exception:** a subframe document download is not routed here; it will surface via DownloadListener. |
| 3 | Scheme `http` for main frame | Never load cleartext. If host is `soet.ac.in`/`www.soet.ac.in`/`api.soet.ac.in`, upgrade to `https://` and re-evaluate; otherwise `Block(INSECURE)` with message. |
| 4 | Scheme `tel`, `mailto`, `sms` | `LaunchSystemIntent`; `Intent.ACTION_DIAL/VIEW/SENDTO` with `resolveActivity` check; failure → snackbar "No app can handle this link". |
| 5 | Scheme `javascript`, `file`, `content`, `intent` | `Block` (WebView content must not navigate to local files/intents; website doesn't use them). |
| 6 | Scheme `data` | If main frame and download hint/DownloadListener → native data download; direct top-level navigation to `data:` → block. |
| 7 | Scheme `blob` | If main frame + user gesture and currentPage origin is `soet.ac.in` → `StartNativeDownload(BLOB)`; else block. |
| 8 | HTTPS + host `drive.google.com` and path matches `/file/d/...`, `/open`, `/uc` (Drive file link patterns) | `StartNativeDownload(HTTP)` (Drive view pages are not useful inside the app WebView; downloads are what the site links to). |
| 9 | HTTPS + host `drive.usercontent.google.com` or `docs.google.com/uc` with file params | `StartNativeDownload(HTTP)` |
| 10 | HTTPS + other `downloadHint` (well-known direct document extension on path, e.g. `.pdf`, `.doc(x)`, `.xls(x)`, `.ppt(x)`, `.zip`, `.csv`, or a known file endpoint) | `StartNativeDownload(HTTP)` |
| 11 | HTTPS + host in `soet.ac.in`, `www.soet.ac.in` | `LoadInWebView` (canonical site; all routes, including `/login`, dashboards, `/sitemap`, `/success-stories`) |
| 12 | HTTPS + host `api.soet.ac.in` (direct top-level navigation, e.g. user long-presses/opens an API link) | `OpenExternal` (browser shows JSON/file), not WebView |
| 13 | HTTPS + any other host | `OpenExternal` in a Custom Tab if available, else system browser. Includes `vikramuniv.ac.in`, `btechresults.vikramuniv.ac.in`, `vikram.mponline.gov.in`, `dte.mponline.gov.in`, `www.aicte.gov.in`, social links, `wa.me` (Custom Tab/browser; WhatsApp app intercepts via App Links if installed), Maps, `www.codedcode.tech` |

Additional notes:

- **Unknown external hosts** are allowed to open in the external browser after user gesture; this is normal browser behaviour and not a security boundary, because external content is outside the WebView sandbox. Non-gesture automatic redirects to external hosts from the site are still passed to the browser only when they are main-frame navigations (browsers do this too); no background loading inside WebView.
- **Custom Tabs** (`androidx.browser`) preferred via `CustomTabsIntent` with `androidx.browser.customtabs.EXTRA_ACTION_BAR_HIDDEN`? Keep default toolbar; fallback `Intent.ACTION_VIEW` with `FLAG_ACTIVITY_NEW_TASK` only if no Activity context. Custom Tabs do **not** share WebView cookies/localStorage, so external sites requiring login need their own sign-in in the browser; our external links are public (results, counselling, university pages, Drive is downloaded natively).
- **`target="_blank"`** links: with multi-window disabled, Chromium delivers them to `shouldOverrideUrlLoading` on the main frame (sometimes without a user gesture flag depending on WebView version). Since the site uses `target="_blank"` for Drive syllabus links and `rel="noopener noreferrer"`, the policy must not require `isUserGesture` for Drive/download routes. Only `blob:` capture requires the current page to be a site page (which it inherently is when DownloadListener fires).
- **DownloadListener-first cases**: anchors whose response is a file (octet-stream/Content-Disposition) never reach `shouldOverrideUrlLoading` as a navigation; DownloadListener handles them. The `looksLikeDownload(url)` pre-check covers Drive view pages and obvious extension URLs so the WebView does not render a Drive page or try to display a PDF (Android WebView cannot render PDFs natively).
- **Boundaries:** only URLs handled by the policy; no generic intent URL handling from web pages (`intent://` blocked), preventing arbitrary component launches.
- **Open in browser:** toolbar overflow action opens the current `soet.ac.in` URL externally (explicit user action). Session will not transfer; a warning is unnecessary because users expect separate browsers, but the menu label is "Open in browser".
- **Broken external links** (e.g. `codedcode.tech` redirect loop): Custom Tabs/system browser handles redirects; if it fails, the browser shows its error. Native code does not probe external links.

### 4.2 Top-level navigation and back handling

- Bottom navigation destinations: **Website**, **Library**, **History**, **Settings**. Internal nav stack holds the active bottom destination; pushing **DocumentViewer** (and document details if desired as a bottom sheet) hides bottom bar.
- System back: if a viewer/details screen is open → pop it. Else if WebView `canGoBack()` → `goBack()`. Else if not on Website tab → return to Website tab. Else standard back (move task to back / predictive back).
- Back does not exit while downloads are active (downloads continue in WorkManager regardless).
- Opening a page visit from History switches to Website tab and calls `webView.loadUrl(url)` (same retained WebView, so session is reused).
- On first app start, Website tab loads `https://soet.ac.in/`.
- Deep links from notifications ("Download complete" → viewer of that document) route via explicit `PendingIntent` to `MainActivity` extras handled idempotently; no exported deep-link scheme is required.

### 4.3 Page-visit recording scope

- Record only committed main-frame `https://soet.ac.in/...` and `https://www.soet.ac.in/...` page loads triggered from WebView (`onPageFinished`), ignoring `about:blank`, frames, downloads and errors.
- Normalize: strip fragment; redact query values for known sensitive keys (`token`, `access_token`, `code`, `auth`, `session`, `state`, `password`) by replacing value with `…` before storing. If a query is present without sensitive keys it may be stored as-is (site pages are route-based; query use is minimal).
- Dedupe: if the newest page visit has the same URL, update its `visitedAt`/title instead of inserting; also ignore an entry within 3 seconds of the newest (reload).
- Cap 500 newest entries; records older than cap deleted on insert (transaction).

---

## 5. Native Download Management

### 5.1 End-to-end flow

```
Trigger (LinkPolicy StartNativeDownload, DownloadListener, or blob bridge)
  → DownloadResolver.resolve(...)                         [pure] → ResolvedRequest
  → DownloadCoordinator.submit(request)
        ├─ validate HTTPS/URL/size policy
        ├─ dedupe by sourceUrl + resolved canonical URL (COMPLETED + file intact → reuse/open existing)
        ├─ create download_records row: QUEUED, attemptCount = 0
        └─ enqueueUniqueWork("download-<recordId>", ExistingWorkPolicy.KEEP, OneTimeWorkRequest)
  → DownloadWorker (CoroutineWorker)
        ├─ mark row DOWNLOADING, attemptCount++, startedAt
        ├─ HttpFileDownloader.fetch(request, onProgress, onHeaders) → staging .part file + metadata
        ├─ validate response (status, scheme, MIME, magic, size, not HTML)   [pure validators]
        ├─ DocumentStore.finalize(...) → move .part into documents/<docId>/, SHA-256, stat
        ├─ dedupe by SHA-256 against existing documents
        ├─ Room @Transaction: insert Document + update record COMPLETED(documentId, …)
        ├─ notification + in-app event "Download complete · Open"
        └─ on failure: row FAILED(code, message), staging deleted; transient errors → Result.retry()
```

Coordination across process death is retained in WorkManager; the DB row is the user-visible record.

### 5.2 Request resolution (pure `DownloadResolver` / `DriveResolver`)

`ResolvedRequest` carries: `sourceUrl` (original), `requestUrl` (final URL to GET), `suggestedFileName?`, `expectedMime?`, `kind`, `headersToSend`, `requiresSiteCookies: Boolean`, `driveFileId?`, `isBlob`, `isData`.

- **Google Drive file links:**
  - Patterns: `https://drive.google.com/file/d/<ID>/view?...`, `.../file/d/<ID>/edit?`, `https://drive.google.com/open?id=<ID>`, `https://drive.google.com/uc?...id=<ID>`, `https://docs.google.com/uc?...id=<ID>`. ID charset `[A-Za-z0-9_-]{10,}`.
  - Resolve to `https://drive.usercontent.google.com/download?id=<ID>&export=download&confirm=t` (verified HTTP 200, `application/octet-stream`, `Content-Disposition` PDF for all 21 live IDs). Fallback direct form `https://drive.google.com/uc?export=download&confirm=t&id=<ID>`.
  - Large-file virus-scan interstitial: `DriveInterstitialHandler` detects when the response is `text/html` and contains Google's confirm form; parses the form action URL + hidden inputs (`id`, `export`, `confirm`, `uuid`, `at`, etc.) from the HTML with a narrow regex/HTML tokenizer (not a full browser) and retries once via GET on the action URL. If parsing fails or HTML persists → `DownloadFailure.DRIVE_INTERSTITIAL`.
  - Expected filename is *not* in the Drive view URL; the direct response supplies `Content-Disposition: attachment; filename="CE III Scheme & Syllabus.pdf"`. Before completion, display title from page link text if captured (we only receive URL from DownloadListener; `DownloadListener` has no anchor text) or "Preparing download…" until headers arrive; fall back to `drive-<ID>` with extension from MIME/magic.
  - Drive links never need site cookies.
- **Direct HTTPS links:** request URL as-is (after relative resolution below).
- **Relative URLs** (e.g. `/uploads/...` from announcement attachments or portal pages): resolve against `https://api.soet.ac.in/` exactly as the site's helper does (prefix host, normalize leading slash). Root-relative and path-relative handled with `java.net.URI.resolve` semantics after base prefixing. Only used when a relative URL reaches native code (DownloadListener provides absolute URLs in practice; policy/resolver stay defensive).
- **`data:` URLs:** RFC 2397 parse (`data:[<mediatype>][;base64],<data>`), size cap before decode, decode to staging; suggested filename `data-<timestamp>` + extension from MIME.
- **`blob:` URLs:** handled by §2.6; resolver returns a Blob request carrying source page origin + blob URL; capture yields staging file + MIME.
- **Query preservation:** keep query parameters on downloads (needed for Drive/tokens in URLs); do not log full URLs in release logs.

`DownloadResolver.looksLikeDownload(url)` is the fast pure predicate used by LinkPolicy: Drive patterns, Drive direct host patterns, or path ending in a document extension (case-insensitive, ignoring query/fragment): `.pdf`, `.doc`, `.docx`, `.xls`, `.xlsx`, `.ppt`, `.pptx`, `.zip`, `.rar`, `.7z`, `.csv`, `.txt`, `.rtf`, `.odt`, `.ods`, `.epub`, plus image extensions `.png`, `.jpg`, `.jpeg`, `.webp`, `.gif` when last path segment has the extension. It intentionally does **not** trigger on normal site routes or pages. `DownloadListener` remains authoritative for anything the site marks as a download.

### 5.3 HTTP download mechanics (`HttpFileDownloader`, `DownloadWorker`)

- **OkHttpClient** (single instance): `connectTimeout 20 s`, `readTimeout 60 s`, `writeTimeout 30 s`, `callTimeout` none (large files), `followRedirects(true)`, `followSslRedirects(true)`, max 10 redirects via `followRedirects` default 20 (tighten with interceptor if needed); HTTP/2 enabled; no logging interceptor in release (debug logging redacts query).
- **Headers sent:**
  - `User-Agent`: WebView's UA string captured from DownloadListener when available (the site expects browser-like downloads; for policy-routed Drive links use the WebView UA from `WebSettings.getDefaultUserAgent(context)`).
  - `Referer`: source page URL for site/API-host downloads only (not for Drive/other hosts).
  - `Accept`: `*/*`.
  - **Cookies:** only for request host `soet.ac.in`, `www.soet.ac.in`, or `api.soet.ac.in`: read via `CookieManager.getInstance().getCookie(requestUrl)` and send `Cookie` header. Never attach cookies to Drive, Google, or any other host. Never copy `Authorization` headers.
  - No custom auth headers, ever.
- **Redirects:** OkHttp follows; each redirect target is re-checked: must stay `https`; if it leaves allowed hosts, **drop Cookie/Referer headers** (OkHttp strips Authorization on host change; we implement a network/application interceptor that removes our explicitly added Cookie header if host changes). Drive redirects to `drive.usercontent.google.com` are allowed. Redirect to non-HTTPS → fail `INSECURE_REDIRECT`.
- **Response validation order:**
  1. HTTP status 200 (or 206 when resuming — range resume out of scope v1; 200 only). 401/403 → `UNAUTHORIZED`; 404/410 → `NOT_FOUND`; 429/5xx → transient retryable; other 4xx → `HTTP_ERROR`.
  2. `finalUrl` scheme HTTPS.
  3. `Content-Type` normalization (strip parameters, lowercase): `text/html`, `application/xhtml+xml` → `UNEXPECTED_HTML` (never saved as a document; no "save page" feature in v1). `application/json` on Drive/direct → `UNEXPECTED_CONTENT`.
  4. `Content-Length` if present: reject 0 (`EMPTY_FILE`), reject > `MAX_DOWNLOAD_BYTES` (default 250 MB, named constant, no setting v1) with `TOO_LARGE`, reject > available free space minus safety reserve (e.g. 50 MB) with `INSUFFICIENT_SPACE`.
  5. Name resolution: `Content-Disposition` `filename*` (RFC 5987/6266) preferred, then `filename`, then claim name from URL path, then Drive page title/magic extension fallback. Sanitize via `FileNames.sanitize` (Unicode-normalize NFC, strip path separators/control chars/leading dots, replace reserved Windows device names, trim trailing dots/spaces, collapse whitespace, cap to 120 chars preserving extension, fallback `document-<timestamp>`). Ensure extension consistency with detected MIME.
  6. Stream to staging file `filesDir/documents/.staging/<recordId>.part` with 64 KB buffer; compute SHA-256 incrementally; count bytes.
  7. Post-stream magic check on first bytes: `%PDF-` → `application/pdf` (if declared `.pdf`/octet-stream/unknown); PNG/JPEG/GIF/WebP signatures → image MIME; ZIP/DOCX? Keep small table; unknown binary → keep declared MIME if credible (`application/octet-stream` stays generic), if magic contradicts a PDF claim or looks like HTML (`<!DOCTYPE html`, `<html`) → `UNEXPECTED_HTML`/`INVALID_FILE` and delete staging. PDFs declared `.pdf` but without `%PDF-` magic are rejected unless the user explicitly imports them (imports are validated less strictly, see §10).
  8. Size 0 after stream → `EMPTY_FILE`. Byte count mismatch with `Content-Length` (when present) → treated as truncated (`INTERRUPTED`), staging deleted, retryable.
  9. Re-check free space after stream; finalize (`DocumentStore.finalize`): rename staging → `filesDir/documents/<documentId>/<fileName>` (same filesystem, atomic `Files.move`/`renameTo`), fsync before rename where feasible.
- **Progress:** `bytesDownloaded` updated in Room at most every 500 ms or 1% (whichever is coarser), `totalBytes` if Content-Length known; UI also observes an in-memory `StateFlow` map for smoother worker progress; DB remains source of truth on restart.
- **Foreground service:** `DownloadWorker` calls `setForeground(createForegroundInfo(...))` when total size unknown or > 2 MB, using a `dataSync` foreground service type (`FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_DATA_SYNC` permissions; Android 14+ restrictions respected). Short downloads complete without foreground notification. Foreground notification shows aggregate "Downloading N documents" progress and a Cancel action; completion notification per document (grouped), channel "Downloads", `POST_NOTIFICATIONS` requested contextually on first download when API ≥ 33 and notifications enabled in Settings. If permission denied, downloads still work and only in-app UI shows progress/completion.
- **Retry policy:** `DownloadWorker` returns `Result.retry()` for transient errors (`IOException` timeouts/connection reset, `INTERRUPTED`, HTTP 408/429/5xx) while `runAttemptCount < 2` with exponential backoff (WorkManager `BackoffPolicy.EXPONENTIAL`, 15 s base) and existing network constraint. Permanent errors → `Result.failure()` data with error code. User-initiated retry from History creates a fresh attempt resetting `status = QUEUED` on the same record, incrementing `attemptCount`, and resetting backoff (`enqueueUniqueWork` with `ExistingWorkPolicy.REPLACE` if previous work finished; never while active). Wi-Fi-only setting adds `NetworkType.UNMETERED` constraint at enqueue time; changing the setting applies to future downloads and optionally offers "Retry now" for waiting ones. If constraints never satisfy, record stays `QUEUED` / "Waiting for Wi-Fi".
- **Cancellation:** notification Cancel action or History cancel calls `WorkManager.cancelUniqueWork("download-<recordId>")`; worker's `finally` deletes its staging file if not finalized and marks record `CANCELLED` (only if it was QUEUED/DOWNLOADING). Cancellation during finalize is not possible (critical section short). Cancel leaves the record in History with status `CANCELLED`; the user may "Remove" terminal records individually.
- **Startup reconciliation:** on `AppContainer` init, launch IO coroutine: any record in `QUEUED`/`DOWNLOADING` whose unique work is not `ENQUEUED`/`RUNNING` in WorkManager → mark `FAILED(INTERRUPTED)` (retry available) and delete stale staging files. Orphan staging files older than 24 h deleted. Documents rows whose file is missing are left but viewer shows `FILE_MISSING` state with cleanup option; optionally report on startup sweep (not auto-delete to avoid hiding data loss).
- **User-facing errors** (`DownloadErrorCode`): `NETWORK`, `TIMEOUT`, `INTERRUPTED`, `UNAUTHORIZED`, `NOT_FOUND`, `HTTP_ERROR`, `UNEXPECTED_HTML`, `UNEXPECTED_CONTENT`, `EMPTY_FILE`, `TOO_LARGE`, `INSUFFICIENT_SPACE`, `INVALID_URL`, `UNSUPPORTED_SCHEME`, `DRIVE_INTERSTITIAL`, `DRIVE_FILE_UNAVAILABLE`, `BLOB_CAPTURE_FAILED`, `DATA_DECODE_FAILED`, `INSECURE_REDIRECT`, `STORAGE_ERROR`, `UNKNOWN`. Each maps to a concise message; `UNAUTHORIZED` message: "This file needs a signed-in portal session. Open the page it came from, then try again." with an action to open `sourcePageUrl` in WebView.

### 5.4 Auth-protected downloads and the Bearer limitation

The site attaches `Authorization: Bearer <token>` from React memory to its API XHRs. Native code cannot (and must not) access that token. For files whose URL requires only the session cookie (common for static uploads served by the API host), sending the WebView's cookies for site/API hosts is sufficient. If the server responds 401/403, the download fails cleanly with `UNAUTHORIZED` and an "Open source page" action. We do not scrape tokens, intercept XHRs, or re-implement auth. This path will be validated at runtime with a real portal account when available; until then it is a documented, bounded risk (Phase 2 confirmed no live attachment examples).

### 5.5 Double-trigger and duplicate handling

- **Double-trigger guard:** `DownloadCoordinator` holds an in-memory LRU of recently routed URL+timestamp (2 s TTL) shared with `SoetDownloadListener` so a link routed by LinkPolicy isn't started again by DownloadListener. Additionally `enqueueUniqueWork` KEEP prevents duplicate work; if a record with same `sourceUrl` is already `QUEUED`/`DOWNLOADING`, return that record instead of creating a new one.
- **Completed duplicate by URL:** existing `COMPLETED` record with same `sourceUrl` and a document whose file exists → open existing document (snackbar "Already in Library · Open") and do not create a new record. If file missing, allow re-download (new record) .
- **Duplicate by content:** after hashing, if another document has same SHA-256 → delete the new document directory, delete queued `Document` insert, update this record to `COMPLETED` with `documentId = existing.id` (history shows completed and linked), notify "Already in Library", do not overwrite existing title/category.
- Dedupe uses a stored **`canonicalKey`** on each download record, computed by pure logic from the resolved request: `drive:<FILE_ID>` for Drive links (so `/view`, `/open`, and `usercontent` forms share one identity) or the normalized original URL without fragment for everything else. The coordinator looks up active/completed records by `canonicalKey`; `documents.source_url` stores the original URL for reference only.

---

## 6. Private Document Storage

### 6.1 Directory layout

All app data lives under the app's private internal storage (`Context.filesDir`, no permissions, unavailable to other apps):

```
filesDir/
├── documents/                         # committed library files (exported via FileProvider read-only)
│   ├── <documentId>/                  # UUID; one directory per document
│   │   └── <sanitizedFileName>        # immutable after finalize
│   └── .staging/                      # in-progress downloads/imports/blob captures (never shared)
│       └── <recordId>.part
└── (Room database lives in databases/, DataStore in files/datastore/)
cacheDir/
└── thumbnails/                        # optional, regenerable, OS-evictable
```

- No files in shared/external storage; no `READ_EXTERNAL_STORAGE`/`WRITE_EXTERNAL_STORAGE`/`READ_MEDIA_*` permissions. `filesDir` is included in automatic backups only if backup were enabled — it is disabled (`allowBackup=false`, plus `dataExtractionRules`/`fullBackupContent` excluding everything for API 31+ device-to-device transfer as well).
- File names are display conveniences only; document identity is the UUID directory. Sharing uses the sanitized file name (Android derives the display name from the FileProvider URI path or `OpenableColumns`).

### 6.2 `DocumentStore` responsibilities

| Operation | Rules |
|---|---|
| `newStagingFile(transferId)` | Creates `.staging/<id>.part` on IO dispatcher; returns handle with output stream/count/SHA-256 digest. |
| `finalize(staging, documentId, fileName)` | Validates staging exists and size > 0; creates `documents/<documentId>/`; atomic move (`java.nio.file.Files.move` with `ATOMIC_MOVE` where supported, fallback `renameTo` same filesystem); fsync file + directory if feasible; returns final file + size. On failure removes partial directory. |
| `deleteDocument(documentId)` | Recursively deletes `documents/<documentId>/`; returns success even if already missing. Never follows symlinks (no symlinks are created; use canonical path prefix check). |
| `fileSize`, `exists`, `totalUsage` | Stat-based; total usage = sum of sizes under `documents/` (excluding `.staging` or including it separately for "in progress"). Cached `StateFlow` updated after mutations. |
| `resolve(documentId, fileName)` | Builds canonical path and verifies it stays within the document's directory (guards against corrupted DB path values). |
| `cleanup()` | Removes `.staging` files not touched for 24 h; removes `documents/<uuid>/` directories that have no matching DB row (or orphan files in a dir that don't match the row's relativePath); removes empty dirs. Run on app start (IO) and after deletes. Never deletes directories when DB is unavailable/locked. |
| `availableSpace()` | `StatFs(filesDir).availableBytes`; used for pre-check and reserve. |

- Free-space policy: require `downloadSize + 50 MB reserve` when `Content-Length` known; when unknown, abort once written bytes exceed `availableBytes - 50 MB` (`INSUFFICIENT_SPACE`) and delete staging.
- Max file size: `MAX_DOCUMENT_BYTES = 250 MB` constant; imports and downloads over limit rejected before copy when size is known, or aborted during copy. (Large enough for syllabus PDFs seen: up to 11.3 MB.)
- Staging files are deleted on any failure/cancel; startup sweep handles process death.
- Read-only access for consumers: viewer uses `ParcelFileDescriptor.open(file, MODE_READ_ONLY)`; FileProvider serves `documents/` via `files-path` with `grantUriPermissions`; nothing exposes the directory.

### 6.3 Integrity and lifecycle invariants

- A `documents` row is inserted **only** in the same Room transaction that marks its `download_records` row `COMPLETED` (or directly by import after `finalize`), after the file exists at its final path.
- `sha256` is computed while streaming; imports compute it during the copy. Used for dedupe and optional future verification.
- Opening a document checks `file.exists()` and `length == sizeBytes`; mismatch/missing → `FileUnavailable` state in viewer (not a crash), with "Remove from Library" action and, for downloads, "Download again" if `sourceUrl` still exists.
- Delete flow: cancel active work if somehow referenced (not possible for completed docs), delete DB row in transaction (history FK `SET NULL`), then `DocumentStore.deleteDocument(id)` + cleanup. If directory deletion fails, startup sweep removes the orphan later.
- No editing of document bytes in-app; title and category are editable metadata only. File name stays fixed so shares/links remain stable.

---

## 7. Document Categorization

### 7.1 Model

`enum class DocumentCategory { SYLLABUS, NOTICE, EXAM, PORTAL, IMPORTED, OTHER }` stored as TEXT enum in Room with `@TypeConverter`. Values are stable identifiers; UI labels: Syllabus, Notices, Exams, Portal, Imported, Other. Favorites (`isFavorite`) are a separate orthogonal flag, not a category.

Rationale for these six:

- `SYLLABUS` — scheme & syllabus PDFs (Drive links and `/api/syllabus` files).
- `NOTICE` — announcements, circulars, notice attachments.
- `EXAM` — exam/result/ordinance/timetable resources linked from the syllabus or results areas.
- `PORTAL` — documents reached from authenticated portal areas (profile/portfolio docs, admin-managed resources, chat attachments if ever saved).
- `IMPORTED` — files the user brought in from device storage or share sheet.
- `OTHER` — anything else (external documents, unknown sources).

`DOCUMENT` origin (`DOWNLOAD` | `IMPORT`) is a separate field; imported docs default to `IMPORTED` category but the user can re-categorize them.

### 7.2 Classification rules (pure `CategoryClassifier`)

Classification runs **once at document creation** using string signals only (never document content) and the result is persisted. User overrides replace it permanently; there is no background reclassification, so no "user-set" flag is needed.

Input: `origin`, `sourceHost`, `sourceUrl` (request URL), `sourcePageUrl`, `sourcePageTitle`, `fileName`, `mimeType`.

Precedence (first match wins). Tokens are matched case-insensitively on word boundaries against URL-decoded tokens (split on non-alphanumeric characters) of the source page path, source page title and file name. "Source page" is the `soet.ac.in` page from which the download was initiated.

| Priority | Signal | Category |
|---|---|---|
| 1 | `origin == IMPORT` | `IMPORTED` |
| 2 | `sourceHost == btechresults.vikramuniv.ac.in`, or strong tokens (`ordinance`, `result`, `results`, `examination`, `timetable`, `datesheet`, `date-sheet`, `grade-card`, `marksheet`) in source page URL/title or file name | `EXAM` |
| 3 | source page path starts `/syllabus`, or source page title/source path tokens include `syllabus` or `scheme`, or file name tokens include `syllabus` or `scheme` (also `sem`/`semester` when request host is Drive or source page is `/syllabus`) | `SYLLABUS` |
| 4 | source page path starts with a portal route (`/student/`, `/student-dashboard`, `/teacher`, `/hod`, `/tpo`, `/admin`, `/manage-syllabus`, `/manage-announcements`, `/alumni`, `/chat`, `/notifications`), or request host is `api.soet.ac.in` with path starting `/uploads` or `/files`, or file name tokens include `resume`, `certificate`, `portfolio`, `id-card` | `PORTAL` |
| 5 | source page path starts `/announcements`, or tokens `notice`, `circular`, `announcement` in source page/title or file name | `NOTICE` |
| 6 | anything else | `OTHER` |

Examples: Drive syllabus PDF from `/syllabus` → `SYLLABUS` (3); announcement attachment `clock-tower-notice.pdf` from `/announcements` → `NOTICE` (5); announcement attachment `exam-timetable.pdf` → `EXAM` (2, user can override); portal resume from `/student/portfolio` → `PORTAL` (4); unknown external PDF → `OTHER` (6).

- Token matching avoids substring false positives (`exam` must not match `example`); rules and token lists are constants in `CategoryClassifier` with one unit test per rule plus precedence cases.
- **Overrides:** the Details sheet lets the user pick any category for any document (including imported). An override updates the single `category` column and is final.

### 7.3 UI

- Library chips: All · Favorites · Syllabus · Notices · Exams · Portal · Imported · Other (counts optional). Search covers title, file name, source page title. Sort: newest acquired, name A–Z, size, recently opened.
- Category is shown as a small colored label/icon on the card; editing in the Details sheet updates instantly via Room Flow.

---

## 8. Download History

### 8.1 Data and state machine

`download_records` persists **every attempt lifecycle**; it is separate from `documents` so failed, cancelled and deleted-document downloads remain visible until the user clears history.

```
           submit / retry                 headers OK, writing
QUEUED ──────────────────────► DOWNLOADING ──────────────► COMPLETED (documentId set)
  │                               │
  │ cancel / constraints cancelled│ failure (permanent or retries exhausted) / cancel / process death reconciled
  ▼                               ▼
CANCELLED                      FAILED (errorCode, errorMessage)
```

- Transitions are written by `DownloadCoordinator` (submit/cancel) and `DownloadWorker` (running/complete/fail) through `DownloadRepository` methods with `WHERE status IN (...)` guards to avoid stale worker updates after cancellation (e.g., a cancelled worker must not overwrite `CANCELLED` with `FAILED`; worker checks DB/`isStopped` before terminal write).
- `attemptCount` increments at each worker start; `startedAt` set at first start (or each retry start), `completedAt` on COMPLETED; `updatedAt` on every progress write (throttled).
- Clearing history deletes all **terminal** records (COMPLETED/FAILED/CANCELLED) and keeps active ones. Deleting an individual history row: allowed for terminal records; for active record, cancels work first. Documents are never deleted by clearing history.
- Completed history entry retains a snapshot of `resolvedFileName`, `sourceUrl`, `sourcePageUrl`, and `documentId`. If the document is later deleted, FK `ON DELETE SET NULL` keeps the history row (shows "Deleted from Library"); tapping it explains the document is no longer available.
- History row cap: keep newest 1,000 terminal records (trim on insert), active records exempt.

### 8.2 UI

- History screen has two tabs: **Downloads** and **Pages** (Material 3 secondary tabs).
- Downloads tab rows: status icon (spinner/queued clock/check/error/cancel), resolved file name (or host/URL last segment while pending), source page title/host, size (bytes downloaded / total for active), time, error message + Retry for failed, Cancel for active, tap completed → open viewer/document details, overflow "Open source page" (if sourcePageUrl exists) and "Remove".
- Failed row "Retry" enabled when `errorCode` is retryable or `sourcePageUrl` exists; resets status to QUEUED and enqueues as in §5.3.
- Pages tab: newest-first visited `soet.ac.in` pages with title, URL path, time; tap → open in Website tab; swipe/overflow delete; "Clear pages". Search by title/URL.
- Empty states explain what will appear.

---

## 9. Imported Documents

Users can bring files from device storage into the private Library without any storage permission and without the website.

### 9.1 Entry points

- **Library → Import** button (and empty state action) launches the Storage Access Framework picker: `ActivityResultContracts.OpenMultipleDocuments` with `arrayOf("application/pdf", "image/*", "application/octet-stream")`? — **Do not restrict by MIME** if we want arbitrary files: use `arrayOf("*/*")` so users can import Office/archive files too; they are stored and can be shared/opened externally, even though in-app viewer supports only PDF/images. The picker returns content URIs with temporary read grants (valid for the Activity lifetime; copy happens immediately).
- Optional (deferred unless requested): incoming **share sheet** target (`ACTION_SEND` / `ACTION_SEND_MULTIPLE` for `application/pdf`, `image/*`, or `*/*` via a separate exported `ImportActivity` alias) that hands the stream to the same `ImportManager` and then opens Library. Because it adds an exported component and intent-validation surface, it is listed as an optional extension in §16; v1 core is SAF picker import only.

### 9.2 Import pipeline (`ImportManager`)

```
content Uri(s)
  → for each URI (sequential on IO dispatcher, progress in ImportViewModel state)
      → ContentResolver.query(OpenableColumns.DISPLAY_NAME, SIZE) for meta (fallback name "imported-<timestamp>")
      → resolve MIME via ContentResolver.getType(uri) (fallback from extension/magic)
      → validate size <= MAX_DOCUMENT_BYTES; pre-check free space
      → FileNames.sanitize(displayName) + extension consistency
      → DocumentStore.newStagingFile("import-<uuid>") ← ContentResolver.openInputStream(uri) copy with 64 KB buffer + SHA-256
      → post-copy magic check: PDF magic / image magic / generic; detect HTML and flag it (not blocked, see below)
      → size > 0 and complete; if SHA-256 already exists in documents → delete staging, report duplicate (open existing)
      → DocumentStore.finalize(staging, newDocumentId, fileName)
      → Room insert documents(origin = IMPORT, sourceUrl = null, category = IMPORTED, mimeType, …)
  → UI summary: imported N, skipped/failed reasons
```

- **No `takePersistableUriPermission`** is needed because the content is copied immediately; the app never keeps content URIs. If the app dies mid-import, the staging file is removed by the startup sweep; no partial document is visible.
- **Validation differences from downloads:** imports are user-chosen local files, so they are **not** rejected for being HTML or unusual MIME. They are still never loaded in WebView; HTML files are stored/shareable/openable only in another app. PDFs without `%PDF-` magic are accepted on import (viewer will show "Cannot open PDF" and offer Open with) rather than blocked, because users may import unusual but valid files; magic detection is used only to correct obviously missing/wrong MIME (e.g., `.pdf` with PNG bytes → MIME `image/png`? Keep MIME from ContentResolver/extension, except if MIME generic and magic detects PDF/PNG/JPEG/GIF/WebP then use detected). Keep this simple and predictable: MIME = resolver type if specific and not `application/octet-stream`, else extension→MIME map, else magic if detected. PDF validation happens at open time.
- **Naming:** sanitized `DISPLAY_NAME`; if empty, `imported-<yyyyMMdd-HHmmss>` + extension from MIME. Duplicate filename from Clash? Document directory is per-UUID so identical file names can coexist across documents; library shows them separately.
- **Dedupe:** same SHA-256 as an existing document → skip import and surface "Already in Library: <title>" with Open action (matches download dedupe rule).
- **Failure handling:** unreadable URI / stream error / size exceeded / no space → that file fails with reason, others continue; staging deleted. Progress UI is a modal/sheet over Library with per-file status; import size limit same 250 MB; no background WorkManager needed (short foreground operation tied to Activity; cancellation stops copy and deletes staging). For very large files the copy runs on IO with a "Cancel" action; if the app is backgrounded mid-import the coroutine may be killed — staging cleaned later, no document row created.
- **Fields for imported docs:** `origin = IMPORT`, `sourceUrl = null`, `sourcePageUrl = null`, `sourcePageTitle = null`, `sourceHost = null`, `category = IMPORTED`, `acquiredAt = now`, `relativePath = <id>/<fileName>`. Editable category/favorite/title; share/open/delete same as downloads. Imported docs are **not** recorded in `download_records` (that table is transfer history); they appear only in Library.
- **Delete / lifecycle:** identical to downloaded documents.

### 9.3 Limits

- 20 files per picker batch is a soft UI guidance (process each sequentially regardless of count, show progress).
- Imported files are untrusted: never rendered by WebView; only shared via read-only URI or opened externally.

---

## 10. Offline Viewing

### 10.1 Offline model

- The Library, document details, History and Document viewer are **100% local**: they read Room and app-private files and require no network permission usage at runtime. Airplane mode or server outage has no effect on them.
- The Website tab naturally requires the network; native offline handling of the website is out of scope (WebView error state only, with Retry).
- Viewer entry points: Library card tap, notification "Open", History completed row. Closing the viewer returns to the previous screen.

### 10.2 Format support

| MIME / type | In-app viewer |
|---|---|
| `application/pdf` | **PDF viewer** via platform `android.graphics.pdf.PdfRenderer` |
| `image/png`, `image/jpeg`, `image/webp`, `image/gif` (first frame), `image/bmp`? (BitmapFactory supports BMP on most versions; restrict to PNG/JPEG/WebP/GIF) | **Image viewer** |
| anything else (docx, xlsx, zip, txt, video, audio…) | Not rendered in-app; "Open with" launches Android chooser (external app), plus Share |

No third-party PDF rendering library is added; `PdfRenderer` is part of the platform (API 21+), keeps APK small, and only rasterizes pages (no JavaScript/embedded file execution). Known limits: password-protected/encrypted or malformed PDFs throw `SecurityException`/`IOException`/`IllegalArgumentException` → show a readable error state with "Open with" and "Share"; PDFs with unsupported features may render partially (surface as "Cannot display this file" if no page renders).

### 10.3 PDF viewer architecture

- `PdfRendererController` (owned by `DocumentViewerViewModel`, `DisposableEffect` closes it):
  - Opens `ParcelFileDescriptor.open(file, MODE_READ_ONLY)` on IO, then `PdfRenderer(pfd)`; reads `pageCount`.
  - **Single-thread confinement:** all calls to `PdfRenderer`/`PdfRenderer.Page` happen on a dedicated single-thread dispatcher guarded by a `Mutex`; `PdfRenderer` must never be used from two threads concurrently. `Page` objects are opened, rendered, and closed within one operation: `renderer.openPage(index)` → configure `Bitmap` (`ARGB_8888`, white background fill for transparency) → `page.render(bitmap, null, null, RENDER_MODE_FOR_DISPLAY)` → `page.close()`.
  - **Resolution:** compute target width = viewport width × device density capped (e.g., max 2048–2560 px on the long side) and scale page dimensions (`page.width/page.height` at 72 dpi → scale to target width; before API 35 dimensions are integer points at 72 dpi). Regenerate higher-resolution bitmap when user zooms beyond a threshold (or render at higher scale for current zoom level, debounced).
  - **Paging UI:** `HorizontalPager` with one page slot per PDF page (page count from renderer) showing rendered bitmap; lazy rendering only for current ± 1 page; keep an LRU `LruCache<Int, Bitmap>` of 3–4 pages, recycle bitmaps evicted from cache (only when not in use) to bound memory (~4 MB per 1080×1520 ARGB page; 4 pages ≈ 16 MB; plus zoom cache).
  - **Zoom:** pinch-to-zoom and double-tap via `transformable`/`graphicsLayer` on the current page container (1×–4×), pan when zoomed; page swipe disabled while zoomed (or nested scroll handled); "Fit width" default.
  - Controls overlay (tap to toggle): back, file title, page indicator "3 / 29", jump-to-page dialog (long-press indicator), share/open-with overflow, and accessible content descriptions.
  - Large documents: render only visible pages; page jump renders target; if `pageCount` enormous (e.g., > 2000), still works lazily; no full-document pre-render, no text extraction (out of scope).
  - Lifecycle: close page bitmaps/renderer on ViewModel cleared or document change; handle `onRenderProcessGone` not relevant (not WebView); catch exceptions in render calls → error state with retry once then "Open with".
  - Rotation/resize: re-render current page at new width; keep page index in ViewModel (`SavedStateHandle`) for process-death restoration of the index (file re-opened from DB).

### 10.4 Image viewer

- Decode bounds first (`BitmapFactory.Options.inJustDecodeBounds = true`), compute `inSampleSize` so decoded bitmap stays under a memory budget (e.g., ≤ 4096 px long side or ≤ 16 MB) for the viewport; decode on IO. GIF/WebP are shown as static images (first frame); animated playback is out of scope. Apply JPEG/TIFF EXIF orientation using platform `android.media.ExifInterface` (available since API 24) on all supported APIs. Decode failures including `OutOfMemoryError` are caught and mapped to the viewer error state with Open with / Share.
- Same zoom/pager-less UI with dark background and top bar.
- Optional: first-page/thumbnail generation in `cacheDir/thumbnails/<docId>.jpg` for Library cards on IO, best-effort, cleared on delete; not required for correctness. Keep as optional polish.

### 10.5 Viewer states

`Loading` → `Ready` | `Error(reason: FileMissing | CorruptOrUnsupported | TooLarge | StorageError)`; Error shows message and actions (Share / Open with / Delete from Library for missing/corrupt). `lastOpenedAt`/`openCount` updated when viewer reaches Ready.

---

## 11. Android Sharing

### 11.1 Outgoing (from the app)

Implemented with `androidx.core.content.FileProvider`, no storage permissions, no WRITE grants.

- **Manifest provider:**

```xml
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="${applicationId}.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
    <meta-data android:name="android.support.FILE_PROVIDER_PATHS"
        android:resource="@xml/file_paths" />
</provider>
```

`res/xml/file_paths.xml` exposes **only** `files-path` → `documents/` (`<files-path name="documents" path="documents/" />`). Staging and other files are never exposed.

- **URI creation:** `FileProvider.getUriForFile(context, "${applicationId}.fileprovider", store.resolve(doc.id, doc.fileName))`. Only called for documents whose file exists; a missing file produces an error snackbar and offers Remove from Library.
- **Single share (`ACTION_SEND`):** `type = doc.mimeType` (fallback `application/octet-stream`), `EXTRA_STREAM = uri`, `EXTRA_TITLE`/`EXTRA_SUBJECT = doc.title`, flags `FLAG_GRANT_READ_URI_PERMISSION`; set `ClipData(ClipData.newRawUri(doc.title, uri))` so the grant applies reliably to the target; wrap in `Intent.createChooser`. Never include DB ids, source URLs, or history in the intent extras (only the file itself and display title).
- **Multi-select share (Library multi-select mode, optional v1 polish):** `ACTION_SEND_MULTIPLE` with `EXTRA_STREAM` list + `ClipData` containing all URIs; all must have the same MIME type → if mixed, use `*/*` or hide multi-share (keep single-share as the baseline requirement; multi-share is optional).
- **Open with (`ACTION_VIEW`):** same read-only URI + MIME + grant flag; used for non-PDF/image documents (and as fallback from viewer error states). `ActivityNotFoundException` → message "No app can open this file type".
- Grant scope is temporary and tied to the target activity's permission; write access is never granted; the provider is not exported so other apps cannot list or fetch files on their own.
- Share/Open-with intents are built in the UI/use-case layer with `FLAG_ACTIVITY_NEW_TASK` only if a non-Activity context is used (a launcher context from Compose should use the Activity context via `LocalContext.current`).
- Sharing a document that is deleted while the chooser/target is starting can fail show an error; acceptable.

### 11.2 Incoming share (optional extension, not required for v1)

If enabled later, add a small exported `ImportActivity` (or intent filter on an alias) accepting `ACTION_SEND`/`ACTION_SEND_MULTIPLE` for `application/pdf`, `image/*`, `text/*` (or `*/*`), reading `EXTRA_STREAM` URIs via `contentResolver.openInputStream` with the same `ImportManager` pipeline and immediate copy, size cap and filename sanitization. Security notes: validate action/type, never trust `EXTRA_TEXT` as a URL to fetch, copy immediately without persisting permissions, finish with a toast/deep link to Library. Deferred to avoid broadening the exported surface before runtime testing.

### 11.3 Receiving/Importing vs Sharing summary

| Direction | Mechanism | Files touched |
|---|---|---|
| Out: Share / Open with | FileProvider read-only URI + temporary grant | One committed document |
| In: Import | SAF `OpenDocument` picker, content copied into private storage | User-selected files |
| In: Share sheet (optional) | Exported activity → `ImportManager` | User-shared stream |

---

## 12. Local Database

### 12.1 Technology and conventions

- **Room 2.8.5** (SQLite) over `soet-connect.db`, schema version 1, `exportSchema = true` with `schemas/` committed to VCS. KSP for DAO/entity codegen (with documented fallback if AGP 9/Kotlin/KSP pairing fails: AGP 8.x/Kotlin matrix or hand-written `SQLiteOpenHelper`, maintaining the same schema).
- Entities use `Long` epoch milliseconds (UTC) for timestamps, `String` enum storage via explicit converters (never `ordinal`), `@ColumnInfo` snake_case names; WAL default; foreign keys enforced (`@ForeignKey`); indices declared on entity.
- **Migrations:** no `fallbackToDestructiveMigration` in release. Every schema change adds a `Migration` and tests; v1 baseline only. Database is created on first access (lazy in `AppContainer`), not on main thread.
- **Database file** lives in `databases/` inside app-private storage, excluded from backup by `allowBackup=false`.
- **Settings** (Wi-Fi-only, notifications enabled, theme, maybe last tab) are stored in **DataStore Preferences** (or SharedPreferences if avoiding an extra dependency) — not in Room; they are key-value UI preferences, not relational data.

### 12.2 Schema (v1)

**`documents`**

| Column | Type | Constraints / notes |
|---|---|---|
| `id` | TEXT | PK, UUID string |
| `title` | TEXT | NOT NULL, editable display title |
| `file_name` | TEXT | NOT NULL, sanitized immutable file name |
| `relative_path` | TEXT | NOT NULL, `<id>/<file_name>` under `documents/` |
| `mime_type` | TEXT | NOT NULL |
| `size_bytes` | INTEGER | NOT NULL |
| `sha256` | TEXT | NOT NULL, **unique index** |
| `origin` | TEXT | NOT NULL, `DOWNLOAD` \| `IMPORT` |
| `source_url` | TEXT | NULL (NULL for imports) |
| `source_page_url` | TEXT | NULL |
| `source_page_title` | TEXT | NULL |
| `source_host` | TEXT | NULL |
| `category` | TEXT | NOT NULL, enum |
| `acquired_at` | INTEGER | NOT NULL (download completion or import time) |
| `last_opened_at` | INTEGER | NULL |
| `open_count` | INTEGER | NOT NULL DEFAULT 0 |
| `is_favorite` | INTEGER | NOT NULL DEFAULT 0 (boolean) |

Indices: `UNIQUE(sha256)`, `INDEX(acquired_at)`, `INDEX(category)`, `INDEX(source_url)`.

**`download_records`**

| Column | Type | Constraints / notes |
|---|---|---|
| `id` | TEXT | PK, UUID string |
| `source_url` | TEXT | NOT NULL, original URL (or data/blob descriptor for display) |
| `canonical_key` | TEXT | NOT NULL, dedupe key: `drive:<FILE_ID>` or normalized URL without fragment |
| `source_page_url` | TEXT | NULL |
| `source_page_title` | TEXT | NULL |
| `resolved_file_name` | TEXT | NULL, set once headers/finalize resolve name |
| `mime_type` | TEXT | NULL, set after resolution |
| `status` | TEXT | NOT NULL, `QUEUED` \| `DOWNLOADING` \| `COMPLETED` \| `FAILED` \| `CANCELLED` |
| `bytes_downloaded` | INTEGER | NOT NULL DEFAULT 0 |
| `total_bytes` | INTEGER | NULL |
| `error_code` | TEXT | NULL |
| `error_message` | TEXT | NULL, sanitized user-safe message |
| `document_id` | TEXT | NULL, FK → `documents.id` ON DELETE SET NULL |
| `work_id` | TEXT | NULL, WorkManager request id (diagnostics/reconciliation) |
| `attempt_count` | INTEGER | NOT NULL DEFAULT 0 |
| `created_at` | INTEGER | NOT NULL |
| `started_at` | INTEGER | NULL |
| `completed_at` | INTEGER | NULL |
| `updated_at` | INTEGER | NOT NULL |

Indices: `INDEX(created_at)`, `INDEX(status)`, `INDEX(canonical_key)`, `INDEX(document_id)`.

**`page_visits`**

| Column | Type | Constraints / notes |
|---|---|---|
| `id` | INTEGER | PK AUTOINCREMENT |
| `url` | TEXT | NOT NULL, normalized/redacted URL |
| `title` | TEXT | NULL |
| `visited_at` | INTEGER | NOT NULL |

Indices: `INDEX(visited_at)`. Retention: newest 500, trimmed transactionally.

### 12.3 DAOs and query patterns

- `DocumentDao`: `observeAll(): Flow<List<DocumentEntity>>` (with filter/sort variants or filter in ViewModel for small datasets), `observeById(id)`, `getById`, `findBySha256`, `insert`, `updateTitle`, `updateCategory`, `setFavorite`, `recordOpened(id, timestamp)` (increments `open_count`), `deleteById`, `getAllForCleanup`, `count`.
- `DownloadRecordDao`: `observeAll(): Flow<List<DownloadRecordEntity>>` ordered `created_at DESC`, `observeActive(): Flow<List<...>>` (`status IN ('QUEUED','DOWNLOADING')`), `getById`, `findActiveByCanonicalKey`, `findCompletedByCanonicalKey`, `insert`, status transition methods with guards (`markDownloading(id, ts)`, `updateProgress(id, bytes, total)` throttled, `markCompleted(id, docId, fileName, mime, ts)`, `markFailed(id, code, msg, ts)`, `markCancelled(id, ts)`, `resetForRetry(id, ts)`), `deleteTerminalById`, `clearTerminal`, `trimToNewestTerminal(1000)`, `getNonTerminal()`.
- `PageVisitDao`: `observeAll()`, `getNewest()`, `upsertNewestOrInsert(...)` (transaction: if newest same URL and within 3 s update timestamp; else insert), `deleteById`, `clear`, `trimToNewest(500)`.
- **Transactions:** a `@Transaction` method in `DownloadRepository` (or a dedicated `LibraryWriteDao`) performs `insertDocument` + `markCompleted` atomically; import wraps `insertDocument` (file already finalized) and duplicate check.

### 12.4 Repository layer and invariants

- `DocumentRepository`: exposes `Flow` mapped to `domain.model.Document`, search/filter/sort helpers, `observeById`, `updateTitle`, `updateCategory`, `toggleFavorite`, `markOpened`, `deleteDocument` (DB delete then `DocumentStore.deleteDocument` + cleanup), `getLibraryStats` (count, total bytes from DB; actual disk usage from store).
- `HistoryRepository`: combines download records + linked document info (observe separately or with a `@Transaction` relation POJO) for History UI; query helpers; clear; delete; trim.
- `DownloadRepository`: state transitions used by coordinator/worker; transactional completion.
- **Startup reconciliation** (in `AppContainer` init on IO): fetch non-terminal records; for each check WorkManager `getWorkInfosByTag`/id; if none running/enqueued → `markFailed(INTERRUPTED)`; run `DocumentStore.cleanup()` comparing directories to DB ids only after DB is ready. Also clean thumbnails for deleted ids if thumbnails implemented.
- **No derived caches in DB** except counters; Room `Flow` invalidates on writes so Library/History/Settings update live without manual refresh. UI state uses `stateIn` with `WhileSubscribed(5s)`.

---

## 13. Optional Go Core

### 13.1 Decision for v1: pure Kotlin, no Go in the APK

Go 1.26.2 is installed, but using it in the APK requires NDK + CMake + `gomobile bind` (large toolchain download, Windows/AGP integration, native ABI packaging) for a very small amount of pure logic that is tightly consumed by Kotlin/Android code. It would add size and build fragility without a user-visible benefit; all Android-specific work (WebView, Room, WorkManager, FileProvider, OkHttp, PdfRenderer) must remain Kotlin anyway. Therefore v1 implements `domain.logic` in pure Kotlin with no Android imports and comprehensive tests.

### 13.2 What qualifies for Go later

Go is reconsidered only if one of these becomes a real requirement:

1. A substantial **cross-platform engine** shared with a non-Android consumer (e.g., a desktop/CLI tool for syllabus/notice ingestion or document indexing).
2. Heavy pure computation where Go's concurrency/performance/library ecosystem is materially better (e.g., full-text PDF extraction + indexing, archive handling, high-throughput dedupe/hashing pipeline, protocol clients).
3. A team decision to standardize shared rule engines in Go.

It is **never** used for: WebView hosting, cookies/session management, file chooser, UI, Room/SQLite access, WorkManager scheduling, notifications, FileProvider, PdfRenderer, or anything requiring Android APIs. Go code would sit behind a pure-function boundary with no Android types.

### 13.3 Integration design (if triggered)

- **Interface in Kotlin domain:**

```kotlin
interface CoreRules {
    fun decideLink(input: LinkPolicyInput): LinkDecision
    fun resolveDownload(input: ResolveInput): ResolvedRequest
    fun classifyCategory(input: CategoryInput): DocumentCategory
    fun sanitizeFileName(input: String, mime: String?): String
}
```

`KotlinCoreRules` is the default pure implementation. A future `GoCoreRules` adapter wraps the bound Go library and returns the same domain models (JSON encoding/decoding at the boundary to keep the gomobile API simple: Go functions take/return JSON strings built from flat DTOs; no cross-language object graphs).

- **Packaging options:**
  1. **Preferred if no NDK:** Go code publishes a small pure-Kotlin/Java-free rule spec; but actual execution on Android needs native libs.
  2. **Gradle AAR:** separate module `:core-go` containing a prebuilt `core.aar` produced by `gomobile bind -target=android` from a `go-core/` module (gomobile generates JNI glue; requires Android NDK + `golang.org/x/mobile`). Optional Gradle flavor `goCore` or product flavor `foss`/`goCore`; debuggable with `BuildConfig.USE_GO_CORE`. AAR variants `arm64-v8a` and `armeabi-v7a` only (drop x86 for phones unless emulator testing needs it), enforcing 16 KB page-size-compatible native libs for Android 15+.
  3. **Standalone Go binary is not an option** for app logic on Android (cannot exec writable binaries; would be brittle and banned by Play policy patterns). No CGo/c-shared manual JNI unless gomobile is unsuitable.
- **Operational rules:** calls must be pure, fast, main-thread-safe for small inputs (resolvers are microsecond work) or dispatched to `Dispatchers.Default` if any Go function can take > a few ms; no file I/O or network in Go (Android process/storage APIs remain Kotlin); no panics across the JNI boundary (Go functions recover and return typed errors); deterministic output for identical inputs.
- **Conformance tests:** the shared JSON fixtures in `app/src/test/resources/core-fixtures/` become the contract. Both `KotlinCoreRules` and `GoCoreRules` are tested against them, including:
  - Link decisions (site pages, Drive link variants, external domains, mailto/tel, http upgrade/block, blob/data);
  - Drive URL → direct URL for all 21 live Drive IDs, plus malformed/unknown-ID cases;
  - `Content-Disposition` parsing (`filename`, `filename*`, UTF-8, quotes, sanitization cases);
  - File-name sanitization (reserved names, long names, Unicode, path traversal);
  - MIME/magic detection for PDF, PNG, JPEG, GIF, WebP, HTML-as-pdf;
  - Category classification precedence examples;
  - Relative URL resolution against `https://api.soet.ac.in/`.
- **Fallback:** choose `KotlinCoreRules` in all builds unless a measured need justifies Go; if the Go AAR fails to load (`UnsatisfiedLinkError`), catch at startup, report in debug only, and fall back to Kotlin.

---

## 14. Security, Privacy and Manifest Summary

### 14.1 Data protection

- All documents, metadata, history and settings are in app-private internal storage; `allowBackup="false"` plus data-extraction rules exclude them from cloud backup and device transfer.
- No analytics/crash SDKs, no ads, no network calls except: (a) WebView traffic to sites the user navigates to (principally `soet.ac.in`, its API, and third-party resources the site embeds), (b) native downloads from URLs the user triggered, (c) external browsers/Custom Tabs opened on request. The native app itself makes **no calls to `api.soet.ac.in` endpoints** in v1.
- Native downloads only accept `https://`; redirects stay HTTPS; cookies are attached **only** to `soet.ac.in`/`www.soet.ac.in`/`api.soet.ac.in` and dropped on any other host; no Authorization header is ever synthesized.
- HTML/XHTML responses are rejected for downloads so login/error/interstitial pages are never saved as documents; PDF magic bytes must match when the target claims `.pdf`; PDFs are rasterized, never executed; HTML files (only possible via user import) never load in WebView.
- Downloaded/imported files are shared only through FileProvider read-only, per-intent URI grants. No `file://` URIs leave the app (Android `FileUriExposedException` prevented by FileProvider).
- Logging: debug-only WebView console; release logs contain no URLs with query strings, no cookies, no credentials, no tokens, no file contents. `DownloadErrorCode` and sanitized messages are stored in history instead of raw exception traces.
- Release build: minify/R8 enabled with keep rules for Room/OkHttp/WorkManager; `WebView.setWebContentsDebuggingEnabled(false)` unless `BuildConfig.DEBUG`.

### 14.2 Manifest essentials

| Item | Value |
|---|---|
| Permissions | `INTERNET`, `ACCESS_NETWORK_STATE`, `POST_NOTIFICATIONS` (runtime, API 33+), `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` |
| Explicitly **not** requested | Storage/media permissions, location, camera, microphone, contacts, `REQUEST_INSTALL_PACKAGES`, `QUERY_ALL_PACKAGES` (use targeted `<queries>` if needed for Custom Tabs/browser resolution) |
| Application | `allowBackup="false"`, `usesCleartextTraffic="false"`, `dataExtractionRules`/`fullBackupContent` excluding all, `theme` Material3 |
| `MainActivity` | exported `true`, launcher intent filter, `configChanges` as in §2.1, `launchMode="singleTop"`, `enableOnBackInvokedCallback` for predictive back handling |
| `FileProvider` | exported `false`, `grantUriPermissions="true"`, `files-path` `documents/` only |
| Foreground service type | declared via WorkManager's `SystemForegroundService` merge (`dataSync`) and `FOREGROUND_SERVICE_DATA_SYNC` permission; Android 14+ `dataSync` timeout limits respected (short/foreground transfers complete well within limits; if a transfer would exceed limits, WorkManager handles stop → reconcile) |
| `POST_NOTIFICATIONS` | requested when user first downloads with notifications enabled; denial never blocks downloads |
| `<queries>` | only what's needed to resolve browser / Custom Tabs / share targets on API 30+ (avoid broad package visibility) |

### 14.3 Threat notes

| Threat | Mitigation |
|---|---|
| Malicious/redirected download saved as PDF | HTTPS-only, MIME + magic validation, HTML rejection, filename sanitization, staging/atomic finalize, never open in WebView |
| Filename path traversal from Content-Disposition | Sanitizer strips separators/control chars; final path built from UUID dir + sanitized leaf; canonical-prefix check in `DocumentStore` |
| Cookie leakage in native HTTP | Cookie header added only for site/API hosts and stripped on cross-host redirect; never attached to Drive |
| Other apps reading documents | Private storage; only explicit per-file read grants via non-exported FileProvider |
| Token/credential capture | Architecture forbids reading/injecting/storing auth; code review checklist enforces no JS bridges on login pages beyond scoped blob bridge |
| Backup extraction | `allowBackup=false` + extraction rules |
| Drive redirect loop/dead external sites | Bounded redirects; Custom Tabs for external links; no native probing |

---

## 15. Verification Plan

### 15.1 JVM-only tests (no device required)

- `domain.logic` unit tests with shared fixtures: `LinkPolicy` truth table, `DownloadResolver`/`DriveResolver` for all 21 live Drive IDs and malformed links, `FileNames`, `ContentDispositionParser`, `MimeTypes`, `MagicBytes`, `CategoryClassifier` precedence, relative URL resolution, `DataUrlDecoder`, query redaction in `UrlRedactor`.
- `DocumentStore` tests using JUnit temp directories (if `DocumentStore` depends on `File`/`java.nio` only, keep Android `Context`-free so it is JVM-testable): staging/finalize/delete/orphan cleanup/free-space guard/sanitizer.
- Repository/DAO tests: Robolectric + in-memory Room if compatible with toolchain; otherwise instrumented tests deferred to runtime batch. At minimum test transaction logic via fake DAOs if repository split allows.
- Error mapping tests: code → message + retryable flag.
- Build checks: `:app:assembleDebug`, unit tests, `:app:lintDebug`, `:app:assembleRelease` (R8); inspect merged manifest/APK permissions with `aapt2`/`apkanalyzer`.

### 15.2 Runtime verification (emulator/device once available)

- Website loads from canonical origin; rotation/tab switch does not reload WebView; back navigation correct; error state on airplane mode.
- Login email/password persists per website's own cookie behaviour; Google sign-in outcome recorded (works or blocked, no workaround attempted).
- Link policy: site pages stay in WebView; Drive syllabus links start native downloads; external links (results, university, MPOnline, WhatsApp, mailto/tel) open externally; `codedcode.tech` failure handled by browser.
- Download a Drive PDF: appears in Library, opens offline in PdfRenderer (airplane mode), filename from Content-Disposition, size/hash correct; duplicate link opens existing; failed/HTML response recorded as failure with message; cancel removes partial file; process kill reconciles.
- Import PDFs and images via SAF; duplicate import handled; imported PDF/image view offline; other types share/open-with.
- Share single document to another app; revoke grant / provider not exported verified via adb; viewer zoom/paging/large pages; delete removes directory and updates history FK; clear browsing data signs out; storage usage updates.

---

## 16. Open Decisions for Confirmation

1. **Approve this architecture as the Batch 2+ implementation baseline** (package layout, Room schema, status names, category set, resolver strategy).
2. **Go:** confirm "pure Kotlin domain logic for v1, optional `GoCoreRules` seam per §13" (no NDK/Gradle AAR work now).
3. **Import scope:** SAF picker import in v1; incoming share-sheet target (`ACTION_SEND` into app) deferred unless wanted.
4. **Max file size:** 250 MB soft cap constant (configurable in code, not user-facing setting) and 50 MB free-space reserve — confirm or adjust.
5. **Tooling approvals from Batch 1 still pending:** Gradle 9.9.4 download to bootstrap wrapper; cmdline-tools + emulator system image/AVD (or physical device); app id/name/minSdk/4-tab shell.

---

## 17. What This Architecture Satisfies (mapping)

| Requested area | Section |
|---|---|
| WebView integration | §2 |
| Existing website authentication | §3 |
| Navigation and external links | §4 |
| Native download management | §5 |
| Private document storage | §6 |
| Document categorization | §7 |
| Download history | §8, §12 |
| Imported documents | §9 |
| Offline viewing | §10 |
| Android sharing | §11 |
| Local database | §12 |
| Optional Go core | §13 |
| Security/manifest/tests | §14, §15 |







