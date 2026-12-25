# Phase 4 — Project Plan & Technical Specification: SOET Connect

Date: 2026-12-24
Status: Planning baseline only. **No application, Gradle, manifest, resource or source files have been created.**
Inputs: `docs/batch-1-analysis-and-plan.md`, `docs/phase-2-website-inspection.md`, `docs/phase-3-architecture.md`.
Repository: Gradle project root is proposed to be `College-app/` (the git repository root is its parent `project-showcase/`).

This document turns the Phase 3 architecture into an executable plan: repository layout, dependency set, decisions, security requirements, milestones, testing strategy, compatibility risks and the exact Batch 2 starting steps. Where a fact could not be verified, it is labelled **Unverified** rather than assumed.

---

## 1. Planning Baseline

### 1.1 Hard constraints (carried from Batch 1 / Phase 2 / Phase 3)

1. Kotlin + Jetpack Compose + Android WebView; the live website `https://soet.ac.in/` is loaded unmodified.
2. The app never modifies the website, never requires website-team work, never adds a separate account system, never implements its own APIs or backend.
3. No login bypass, no credential/JWT capture, no DOM scraping, no authentication reimplementation; website login/registration/approval are reused as served.
4. No Firebase, cloud backend, analytics, crash reporting or external sync. All user documents and history stay in app-private storage.
5. Go is optional and excluded from the v1 APK; pure Kotlin `domain.logic` has no Android imports and provides a clean seam for an optional future Go core.
6. Everything unknown is verified before being depended upon.

### 1.2 Verified vs unverified inputs

| Area | Verified (as of 2026-12-24) | Unverified / to validate |
|---|---|---|
| Host environment | Windows 11, Ryzen 5 5600H, 15.4 GB RAM, ~26 GB free on `Y:`, WHPX available, internet OK | — |
| Java | Microsoft OpenJDK 21.0.11 (default), JDK 17.0.11, Corretto 17.0.15 available | Which JDK Gradle daemon uses by default (plan: JDK 21 via `JAVA_HOME`, toolchain/bytecode target 17) |
| Android SDK | `C:\Users\piyus\AppData\Local\Android\Sdk`; platform `android-36.1`, build-tools `36.1.0`/`37.0.0`, platform-tools 37.0.0, emulator binary, licenses accepted | `ANDROID_HOME` unset (must supply `local.properties`); no `cmdline-tools`/`sdkmanager`; no system image/AVD; no connected device |
| Build tools | Gradle **not installed**; no wrapper/cache; Gradle 9.9.4 is current on services.gradle.org and its `gradle-9.9.4-bin.zip` (135,071,037 bytes) is reachable | Gradle wrapper generation and download require approval; checksum to be verified on download |
| Go / NDK | Go 1.26.2 installed; no `gomobile`, no NDK, no CMake | Not needed for v1 |
| Repository | `College-app/` contains only `docs/` (3 earlier docs); unrelated `AutoScale-Notify/` work exists in the parent repo and must not be touched | Nothing else |
| Website & API | Phase 2 live checks (see §1.3) | Auth-gated flows, live announcement attachments, Google sign-in in WebView, runtime WebView behaviour |
| Dependency versions | Latest stable artifact POMs/metadata fetched from Google Maven / Maven Central on 2026-12-24 (see §3) | **Compatibility matrix** (AGP 9.5.3 + Gradle 9.9.4 + Kotlin 2.5.0 + KSP 2.3.16 + Compose BOM 2026.12.00) not yet built; KSP/Kotlin pairing not yet proven |
| App identity & UX | Proposed: `in.ac.soet.connect`, "SOET Connect", minSdk 26, target/compileSdk 36, 4 tabs | Not yet confirmed by user |

### 1.3 Website facts that constrain the plan

- Host `soet.ac.in` is a Cloudflare-fronted React SPA shell (~8.7 KB HTML); every path returns the same 200 HTML shell, including unknown routes and `/api/*` on the site host.
- The backend is a separate host, `https://api.soet.ac.in/` (JSON `/api/*`; public `/api/announcements` and `/api/branches` returned 200; protected endpoints returned 401 `{"error":"Unauthorized: Missing token"}`).
- `http://soet.ac.in/` and `https://www.soet.ac.in/` both serve 200 without redirecting; no HSTS observed. Native code must enforce HTTPS and the canonical origin.
- Public syllabus files are **only** Google Drive view links (`https://drive.google.com/file/d/<ID>/view?usp=drive_link`) embedded in the bundle: 27 programmes, 9 B.Tech programmes with files, 29 semester entries, 21 unique file IDs. All 21 verified as PDFs via Google's direct-download endpoint (`application/octet-stream` + `Content-Disposition: attachment; filename="…pdf"`, 0.62–11.3 MB). The app never depended on this being verified at planning time; the live checks are evidence for the resolver design.
- Announcement attachments exist as a UI feature in the shipped bundle but the only live public announcement has `attachments: []`; no live attachment URL has ever been observed.
- API cold starts can time out once and succeed on retry.
- Login page uses email/password plus Google Identity Services (students); a `withCredentials` JWT flow keeps the token in page memory; session persistence across cold start is unknown without an account.
- External destinations are on other hosts: `vikramuniv.ac.in`, `btechresults.vikramuniv.ac.in`, `vikram.mponline.gov.in`, `dte.mponline.gov.in`, `www.aicte.gov.in`, Google Drive, `wa.me`, Google Maps, social networks. `www.codedcode.tech/society` currently loops 301 between `www` and apex.

---

## 2. Proposed Repository Structure

Only the files shown as **planned** will be created in later batches; nothing in this tree exists yet except `docs/`.

```text
College-app/
├── .gitignore                          # Gradle, Android Studio, local.properties, keystores, build outputs
├── README.md                           # project overview, build/run instructions, independence statement
├── settings.gradle.kts                 # pluginManagement + dependencyResolutionManagement, include(":app")
├── build.gradle.kts                    # root: plugin aliases apply false
├── gradle.properties                   # JVM args, AndroidX, Kotlin/AGP flags, non-transitive R
├── gradle/
│   ├── libs.versions.toml              # single version catalog (all versions from §3)
│   └── wrapper/
│       ├── gradle-wrapper.jar          # generated by the bootstrap Gradle distribution
│       └── gradle-wrapper.properties   # distributionUrl → gradle-9.9.4-bin.zip (+ checksum)
├── gradlew                             # generated; committed
├── gradlew.bat                         # generated; committed
├── local.properties                    # machine-only sdk.dir; git-ignored, never committed
├── docs/
│   ├── batch-1-analysis-and-plan.md
│   ├── phase-2-website-inspection.md
│   ├── phase-3-architecture.md
│   └── phase-4-project-plan.md         # this document
└── app/
    ├── build.gradle.kts                # application + kotlin + compose + ksp, android config, dependencies
    ├── proguard-rules.pro              # release/R8 keep rules (Room, OkHttp, WorkManager, app models)
    ├── schemas/                        # Room exported schemas committed (e.g. 1.json)
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── res/
        │   │   ├── values/             # strings, colors, themes
        │   │   ├── xml/file_paths.xml  # FileProvider: files-path → documents/
        │   │   ├── xml/backup_rules.xml / data_extraction_rules.xml
        │   │   ├── drawable/           # app icon, vector icons (no third-party icon dependency required)
        │   │   └── mipmap-*/           # launcher icons
        │   └── java/in/ac/soet/connect/
        │       ├── SoetConnectApp.kt     Application; creates AppContainer; startup reconciliation
        │       ├── AppContainer.kt       manual DI wiring
        │       ├── MainActivity.kt       single exported activity; Compose content; back handling
        │       ├── ui/theme/             Material3 color scheme, typography, shapes
        │       ├── ui/navigation/        RootScaffold, bottom destinations, routes, predictive back
        │       ├── ui/common/            shared composables: empty/error states, dialogs, formatters
        │       ├── ui/web/               WebsiteScreen, WebViewOwner, WebViewFactory, SoetWebViewClient,
        │       │                         SoetWebChromeClient, SoetDownloadListener, BlobBridge, FileChooserHost
        │       ├── ui/library/           LibraryScreen, DocumentCard, DocumentDetailsSheet, ImportSheet,
        │       │                         DocumentViewerScreen, PdfViewer, ImageViewer, viewer ViewModels
        │       ├── ui/history/           HistoryScreen, DownloadsTab, PagesTab, rows
        │       ├── ui/settings/          SettingsScreen, storage summary, clear-data confirmation
        │       ├── domain/model/         pure Kotlin models/enums (Document, DownloadRecord, statuses, categories,
        │       │                         LinkDecision, ResolvedRequest, error codes, inputs)
        │       ├── domain/logic/         pure Kotlin: LinkPolicy, DownloadResolver, DriveResolver,
        │       │                         RelativeUrlResolver, DataUrlDecoder, FileNames, ContentDispositionParser,
        │       │                         MimeTypes, MagicBytes, CategoryClassifier, UrlRedactor
        │       ├── domain/usecase/       StartDownloadUseCase, ImportDocumentsUseCase, DeleteDocumentUseCase,
        │       │                         RetryDownloadUseCase, ClearBrowsingDataUseCase
        │       ├── data/db/              AppDatabase, entities (DocumentEntity, DownloadRecordEntity,
        │       │                         PageVisitEntity), DAOs, converters, transactions
        │       ├── data/repository/      DocumentRepository, DownloadRepository, HistoryRepository,
        │       │                         SettingsRepository (DataStore)
        │       ├── data/storage/         DocumentStore, StoragePaths, FreeSpace, (optional) ThumbnailCache
        │       ├── data/download/        DownloadCoordinator, DownloadWorker, HttpFileDownloader,
        │       │                         DriveInterstitialHandler, DownloadNotifier, DownloadErrorMapper
        │       ├── data/imports/         ImportManager, DocumentMetaReader
        │       └── util/                 network observer, FileProvider/intent helpers, constants, time formatting
        ├── test/
        │   ├── java/in/ac/soet/connect/
        │   │   ├── domain/logic/         unit tests for every pure logic class
        │   │   ├── data/storage/         DocumentStore tests (JVM temp dirs)
        │   │   ├── data/db/              DAO/repository tests (Robolectric, if toolchain permits)
        │   │   └── data/download/        error mapping, worker input validation tests
        │   └── resources/core-fixtures/  JSON conformance fixtures (also future Go-core contract)
        └── androidTest/                  only when runtime target exists (Compose UI + Room device tests)
```

### 2.1 Structural rules

- **Single Gradle project root** at `College-app/`; `:app` is the only module in v1. Packages match the architecture in Phase 3 §1.4.
- `domain.model` and `domain.logic` contain **no `android.*`, Room, Compose, OkHttp or WorkManager imports**; testable on the JVM without Robolectric.
- Room entities/DAOs live only in `data.db`; they map to domain models in repositories. No entity leaks to Compose.
- No code generation scaffold noise beyond what Android Studio/Gradle creates; no unused sample tests.
- `.gitignore` will include: `.gradle/`, `build/`, `app/build/`, `local.properties`, `.idea/`, `*.iml`, `.kotlin/`, `captures/`, `.cxx/`, `*.jks`, `*.keystore`, `.externalNativeBuild/`, `obj/`.
- `local.properties` (`sdk.dir=C\:\\Users\\piyus\\AppData\\Local\\Android\\Sdk`) is created for local builds only and never committed.
- Future optional modules (not created in v1): `:core-go` for a Go AAR, or extracted `:core-domain` — only if Phase 3 §13 triggers are met.
- Documentation stays in `docs/`; no build artifacts or downloaded site bundles/temp files are placed in the repository.

---

## 3. Required Dependencies

All versions below were checked against Google Maven / Maven Central metadata and POM existence on **2026-12-24** and are the latest **stable** releases at that time. Selecting them in the version catalog is part of Batch 2; **the combination has not been compiled yet**.

### 3.1 Build toolchain

| Component | Proposed version | Evidence | Notes |
|---|---|---|---|
| JDK for Gradle | Microsoft OpenJDK **21.0.11** (already installed) | Phase 1 | Java/Kotlin bytecode target **17**; Android Studio JBR 21 also available |
| Gradle | **9.9.4** | Current version on services.gradle.org; bin zip reachable (135,071,037 bytes) | Not installed; must be downloaded once to generate the wrapper. Wrapper distribution + checksum committed |
| Android Gradle Plugin | **9.5.3** | `com.android.tools.build:gradle` latest stable in metadata | AGP 9 line has built-in Kotlin support and may require specific Gradle/JDK versions — **validate on first sync** |
| Kotlin | **2.5.0** | `kotlin-gradle-plugin` latest stable | Compose compiler plugin same version (marker POM verified 200) |
| Compose compiler Gradle plugin | **2.5.0** (`org.jetbrains.kotlin.plugin.compose`) | Marker artifact verified 200 on Maven Central | Applied with Kotlin 2.x |
| KSP | **2.3.16** (`com.google.devtools.ksp`) | Latest KSP Gradle plugin version in metadata | **Pairing with Kotlin 2.5.0 not yet verified**; fallbacks: matching KSP release if one exists, AGP 8.x stable pair, or hand-written `SQLiteOpenHelper` |
| compileSdk / targetSdk | **36** | Installed platform is `android-36.1` (only) | Validate AGP DSL for SDK 36/36.1 with installed platform; if AGP demands `compileSdk = 36` platform and only 36.1 exists, install `platforms;android-36` or use supported minor-version syntax (needs cmdline-tools) |
| minSdk | **26** | Proposed (Android 8.0) | Confirmation pending |
| Build tools | installed `36.1.0` / `37.0.0` | Phase 1 | AGP picks its required minimum; no explicit pin unless needed |

### 3.2 Runtime libraries (version catalog candidates)

| Artifact | Version | Verified | Used for |
|---|---|---|---|
| `androidx.compose:compose-bom` | **2026.12.00** | Metadata; BOM POM exists; maps `compose.ui` **1.13.1**, `material3` **1.5.0** | Aligns Compose artifacts |
| `androidx.compose.ui:ui`, `foundation`, `material3` | via BOM (ui 1.13.1, material3 1.5.0) | BOM POM | UI |
| `androidx.compose.ui:ui-tooling-preview` / `ui-tooling` (debug) | via BOM | BOM | Previews/tooling |
| `androidx.activity:activity-compose` | **1.13.1** | Metadata | Compose activity integration, `ActivityResult` |
| `androidx.navigation:navigation-compose` | **2.10.2** | Metadata | Bottom destinations + viewer route |
| `androidx.lifecycle:lifecycle-runtime-compose` | **2.11.1** | Metadata | `collectAsStateWithLifecycle`, lifecycle |
| `androidx.lifecycle:lifecycle-viewmodel-compose` | **2.11.1** | POM verified | ViewModel in Compose; `SavedStateHandle` |
| `androidx.core:core-ktx` | **1.20.0** | Metadata | KTX helpers, `FileProvider` (core) |
| `androidx.browser:browser` | **1.10.0** | Metadata + POM | Custom Tabs for external links |
| `androidx.webkit:webkit` | **1.18.0** | Metadata (+ 1.19.0-alpha04 exists, not used) | `WebViewCompat`, feature checks, scoped WebMessageListener |
| `androidx.room:room-runtime`, `room-ktx` | **2.8.5** | Metadata + POM | Local SQLite database, coroutines/Flow |
| `androidx.room:room-compiler` (KSP) | **2.8.5** | POM verified | Room codegen |
| `androidx.work:work-runtime-ktx` | **2.12.0** | Metadata + POM | Background download worker |
| `androidx.datastore:datastore-preferences` | **1.3.0** | Metadata + POM | Settings only (not documents/history) |
| `com.squareup.okhttp3:okhttp` | **5.5.1** | Metadata + POM | Native HTTP downloads |

### 3.3 Test libraries

| Artifact | Version | Verified | Used for |
|---|---|---|---|
| `junit:junit` | **4.13.2** | POM verified | Unit tests |
| `org.jetbrains.kotlinx:kotlinx-coroutines-test` | **1.11.0** | Metadata | Coroutine/Flow tests |
| `org.robolectric:robolectric` | **4.18.1** | Metadata | Optional JVM-side Room/Android tests (SDK 36 support must be validated; add only if used) |
| Compose UI test artifacts (`ui-test-junit4`, `ui-test-manifest`) via BOM | BOM-managed | `ui-test-junit4:1.13.1` POM verified | Instrumented UI tests only once runtime target exists |
| `androidx.work:work-testing` | same as WorkManager (2.12.0) | Not fetched; add when worker tests begin | Optional WorkManager testing |

### 3.4 Explicitly excluded dependencies

- **Hilt/Dagger, Koin, etc.** — manual `AppContainer` DI is sufficient; avoids annotation processing and AGP 9/KSP friction.
- **Firebase / Play Services / analytics / crash SDKs / ads** — prohibited by requirements.
- **Third-party PDF renderer** (PdfBox-Android, MuPDF, etc.) — platform `PdfRenderer` keeps APK small, avoids native/AGP risk and avoids extra licences.
- **Image loading library (Coil/Glide)** — local file thumbnails/images only; `BitmapFactory` is enough.
- **Retrofit/Moshi/kotlinx-serialization** — native app makes no JSON API calls in v1; pure OkHttp. (JSON only appears in unit-test fixtures, parsed with a tiny test helper if needed; no runtime dependency.)
- **Material icons extended** — use a small set of vector drawables to avoid a large dependency; revisit only if icon coverage becomes painful.
- **Room KAPT / kapt plugin** — KSP only (fallback path documented if KSP fails).
- **Go / gomobile / NDK / CMake** — excluded from v1.
- **`androidx.documentfile`, permissions libraries** — SAF platform APIs and `core-ktx` cover imports.

### 3.5 Dependency validation and fallbacks (first thing in Batch 2)

1. Create minimal catalog + project, run `gradlew.bat :app:assembleDebug` with Gradle 9.9.4/JDK 21 and bytecode target 17.
2. If AGP 9.5.3's built-in Kotlin conflicts with applying `org.jetbrains.kotlin.android` 2.5.0, follow AGP 9 documented setup; do not mix both models blindly.
3. If KSP 2.3.16 does not run with Kotlin 2.5.0, check KSP release notes for the matching version; if none works, fall back to the newest AGP 8.x + Kotlin 2.x + KSP triple verified together, or implement Room via hand-written `SQLiteOpenHelper` while keeping the same DAO/repository API surface.
4. If `compileSdk = 36` cannot resolve against only `android-36.1`, either install platform 36 once approved or use AGP's supported minor-SDK syntax; otherwise compile against the installed 36.1 level only if AGP accepts it and targetSdk 36 semantics are preserved. This is an explicit Batch 2 validation item, not an assumption.
5. Record the final, actually-built versions in `gradle/libs.versions.toml`, `docs/` status and the Batch 2 report. Prefer the latest stable set above unless a documented incompatibility forces a fallback.

---

## 4. Architecture Decisions

Decisions below are the Phase 3 baseline restated as ADRs for traceability. Status "Proposed" means awaiting user confirmation before Batch 2 implementation; "Provisional" means depends on Batch 2 toolchain validation.

| ID | Decision | Rationale | Consequences / alternatives | Status |
|---|---|---|---|---|
| ADR-01 | **Single-module, single-activity Jetpack Compose app** (`:app`, `MainActivity`) with manual DI (`AppContainer`) and MVVM + repositories | Small team/scope; fewest moving parts; avoids Hilt/KSP extra risk; screen-level ViewModels with `Flow` state | Package boundaries kept clean enough to extract modules later; Hilt not used | Proposed |
| ADR-02 | **Website owns authentication and account lifecycle** (login, Google sign-in, registration, roles, approval, logout) | Phase 2 shows complete existing portal auth; no account backend wanted; avoids credential/token handling and ToS friction | No native login/logout/session UI; session persistence is website-defined; Google sign-in may be blocked by Google inside WebView | Proposed |
| ADR-03 | **Retained WebView** owned by `WebViewOwner` (ViewModel, application context), detached/reattached on tab switches and rotation; `configChanges` for orientation/size | Preserves page state, React in-memory JWT, scroll position and file-chooser flows without reloading | Must handle `onRenderProcessGone` recovery and Activity finishing cleanup; no multi-window support | Proposed |
| ADR-04 | **Web site and native app separated by `LinkPolicy`**: site hosts stay in WebView; Drive/document links → native download; external HTTPS → Custom Tab/browser; `blob:`/`data:` → native; non-HTTPS blocked/upgraded | Prevents WebView from trying to render PDFs/Drive pages or trapping users on external sites; centralizes all URL rules in one pure, testable function | External hosts open outside app session; policy needs maintenance if site adds new download link formats | Proposed |
| ADR-05 | **Pure Kotlin domain logic in `domain.logic`/`domain.model` with no Android imports**; optional future Go core behind `CoreRules` | Unit-testable on JVM; stable seam for Go; avoids forcing Go/NDK into v1 | Duplicate rule implementations must share JSON fixtures if Go is added | Proposed |
| ADR-06 | **No Go in v1 APK**; revisit only for a substantial cross-platform engine (e.g., full-text PDF engine/CLI consumer) | No `gomobile`/NDK/CMake installed; candidate logic is small and tightly coupled to Android; avoids build fragility and APK size increase | If triggered later: AAR + `CoreRules` adapter + fallback | Proposed |
| ADR-07 | **Room is the single metadata/history source of truth; `filesDir/documents/` is the content source of truth; DataStore Preferences holds settings only** | Reactive Compose flows, transactional completion, offline-first; clean separation of config vs content | Schema migrations required in future; no destructive migrations | Proposed |
| ADR-08 | **Download pipeline = pure resolver → `DownloadCoordinator` → WorkManager `DownloadWorker` → OkHttp streaming → `DocumentStore` staging/atomic rename + SHA-256 → Room transaction** | Survives process death; streams large files safely; never inserts a document before bytes are validated; dedupes by canonical URL/Drive ID and SHA-256 | WorkManager/foreground-service complexity; native HTTP must replicate only cookie/referer rules (no Bearer) | Proposed |
| ADR-09 | **Google Drive links resolved to `https://drive.usercontent.google.com/download?id=<ID>&export=download&confirm=t` with interstitial fallback** | Live verification: all 21 public Drive IDs return 200 octet-stream PDFs from this endpoint; view pages don't download | Dependence on Google's public link semantics; if Google changes behaviour, fallback to `/uc?export=download` and show a clear error; user can open link in browser | Proposed |
| ADR-10 | **All documents/imports stored app-private under `filesDir/documents/<uuid>/<sanitized-name>`; no storage permissions; sharing only through non-exported `FileProvider`** | Data minimization, privacy, no scoped-storage friction on any API level | App uninstall removes all documents; no automatic backup (by design); users must export via Share/Save if they want copies | Proposed |
| ADR-11 | **Offline viewing with platform `PdfRenderer` (PDF) and `BitmapFactory` (images); other types open externally** | No third-party PDF dependency, no WebView loading of untrusted files, fully offline | Encrypted/complex PDFs may fail → clear error + Open with/Share; no text search or annotation | Proposed |
| ADR-12 | **Fixed category enum** `SYLLABUS, NOTICE, EXAM, PORTAL, IMPORTED, OTHER`, classification once from URL/title hints, user override stored; origin (`DOWNLOAD`/`IMPORT`) and favorite separate | Predictable filters, simple schema, no content scanning, no reclassification surprises | Limited set; new categories need DB migration/UI addition | Proposed |
| ADR-13 | **History decoupled from documents** via `download_records.document_id` FK `ON DELETE SET NULL`; records persist after document deletion and capture failed/cancelled attempts; `page_visits` capped and redacted | Users can see and retry failures; deleting a file doesn't erase the audit-like trail until cleared | Additional table/cleanup logic; retention caps needed | Proposed |
| ADR-14 | **Imports via SAF picker copied into private storage with immediate revocation of URI access; incoming share-sheet target deferred** | No storage permissions, no long-lived URI grants, same Library pipeline; avoids adding an exported activity before runtime review | Users must use Import button (not Android Share menu) in v1; optional extension documented | Proposed |
| ADR-15 | **Toolchain baseline: Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, KSP 2.3.16, JDK 21 / bytecode 17, compile/target 36, min 26** | Latest stable artifacts all verified present on repositories on 2026-12-24 | Compatibility not yet compiled; fallback matrix defined in §3.5; final versions recorded after Batch 2 validation | Provisional |
| ADR-16 | **No backup/cloud/analytics; cleartext traffic disabled; release logging redacted; debug WebView inspection only** | Privacy requirement and small attack surface; documents/history may contain personal data | User data isn't restored on device migration; support relies on in-app descriptions | Proposed |

---

## 5. Security Considerations

### 5.1 Data inventory

| Data | Where stored | Sensitivity | Shared/exported? | Backup |
|---|---|---|---|---|
| Downloaded/imported documents | `filesDir/documents/` (private) | Potentially personal (resumes, certificates, notices) | Only on explicit Share/Open with via temporary read-only URI | No |
| Document metadata, history, page visits | Room DB in `databases/` (private) | Personal usage history; source URLs | No | No |
| User preferences | DataStore Preferences (private) | Low | No | No |
| Website cookies/localStorage/session | WebView site-data directory (private) | Portal session credential equivalent | No | No |
| Credentials/JWT | Never stored/read by native code; page memory/cookies under website control | High | Never | No |
| In-progress downloads | `filesDir/documents/.staging/` | Same as documents | Never (not exposed by FileProvider) | No |

**Data not collected:** no contacts, location, device identifiers, analytics, crash telemetry, or advertising ID; no data leaves the device except direct requests the user triggers (website, downloads, external links).

### 5.2 Controls by area

**WebView / website boundary**
- JavaScript and DOM storage required; file/content access disabled; mixed content `NEVER_ALLOW`; `usesCleartextTraffic="false"`; `safeBrowsingEnabled`; `javaScriptCanOpenWindowsAutomatically=false`; `setSupportMultipleWindows(false)`; SSL errors cancel unconditionally; permission/geolocation requests denied.
- `shouldInterceptRequest` is not overridden; no DOM scraping/injected helpers on site pages; default user agent unchanged; WebView debugging enabled only in debug builds.
- The only JS bridge is the `blob:` capture message channel restricted to `https://soet.ac.in` and `https://www.soet.ac.in`; it is used only for a user/download-listener-triggered blob; no other `@JavascriptInterface` is exposed. If `WebViewFeature.WEB_MESSAGE_LISTENER` is unavailable, the download fails with a clear message (no `addJavascriptInterface` fallback that would expose methods to all pages).
- Third-party cookies accepted for Google Identity Services/Turnstile compatibility; cookies flushed on stop. Clearing browsing data clears cookies, DOM storage and cache with an explicit sign-out warning.
- External links never load in the WebView; non-HTTPS main-frame requests are never loaded; `javascript:`, `file:`, `content:`, `intent:` navigations are blocked.

**Native network / downloads**
- HTTPS only for request and every redirect; redirect limit; cross-host redirects strip site `Cookie`/`Referer` headers. Cookies attached **only** for `soet.ac.in`, `www.soet.ac.in`, `api.soet.ac.in`; no `Authorization` header is ever constructed. No cookies sent to Google Drive.
- No native calls to private website APIs; the app's network surface is limited to user-triggered document URLs and WebView page loads.
- Response validation: HTTP status allowlist; reject HTML/XHTML; size cap (250 MB), free-space reserve (50 MB); PDF magic-byte check; streaming to `.part`; SHA-256; atomic rename; DB row only after validated finalize. Error mapping never exposes raw stack traces to UI or logs.
- OkHttp timeouts and retry limits prevent unbounded background work; redirects/HTML interstitials on Drive handled once with bounded fallback; no automatic retry of permanent failures.
- WorkManager unique work; cancellation is cooperative and removes staging; startup reconciliation cleans interrupted transfers and orphan staging.

**Storage / file system**
- All documents in app-private filesDir; no external/shared storage or storage/media permissions; `allowBackup="false"` plus data-extraction rules exclude everything from cloud backup and device transfer.
- `DocumentStore` builds paths from UUID directories and sanitized leaf names, rejects separators/control chars/reserved names/traversal components, canonical-prefix checks before serving/deleting; no symlinks.
- Delete removes DB row and directory; orphan sweep only removes directories not referenced by DB and older staging files; avoids deleting during an active transfer.

**Sharing / intents**
- `FileProvider` exported `false`, `grantUriPermissions=true`, exposing only `documents/`; one read-only URI grant per explicit share/open-with intent (`FLAG_GRANT_READ_URI_PERMISSION`, `ClipData`); no write grants, no folder grants, no `file://` URIs.
- External intents (`mailto:`, `tel:`, browser/Custom Tabs) wrapped in `ActivityNotFoundException` handling; only HTTPS URLs or explicit user link choices leave WebView; `intent://` scheme blocked.
- Notification deep links are explicit PendingIntents (`FLAG_IMMUTABLE`) to `MainActivity` with document id; no exported deep-link router.
- Task/recents: documents are not shown in recents previews beyond normal Compose UI (optional `FLAG_SECURE` can be considered if user requests; not enabled by default because it affects website screenshots).

**Privacy / logging / release**
- Release logs contain no query-string URLs, cookies, credentials, tokens, document contents or file paths with user identifiers; debug logs stripped/guarded by `BuildConfig.DEBUG`.
- No analytics/crash/ads SDK dependencies; dependency list small and auditable; lockfile/version catalog committed.
- Release build enables R8/minify with documented keep rules; `android:debuggable="false"`; WebView debugging off; unsigned release handled per user (no release keystore created unless asked; debug signing for verification builds).
- Third-party fonts/CSS/icons for the website are loaded by the WebView from their existing CDNs; native UI uses system fonts, no extra network calls.
- Rooted/compromised devices and screen-capture by other apps are outside the threat model of a standard Android app; documented as a limitation.

### 5.3 Permissions plan

| Permission | Why | User-visible timing |
|---|---|---|
| `INTERNET`, `ACCESS_NETWORK_STATE` | Website WebView + native document downloads + WorkManager network constraint | Install-time (normal) |
| `POST_NOTIFICATIONS` | Optional completion/progress notifications (API 33+) | Requested when the user first downloads with notifications enabled in Settings; denial does not block downloads |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | Long-running downloads via WorkManager foreground mode | Install-time; only used while transferring |
| **Not requested** | Storage/media, location, camera, microphone, contacts, phone, `REQUEST_INSTALL_PACKAGES`, `QUERY_ALL_PACKAGES` | — |

### 5.4 Security acceptance checklist (verified in later batches)

- [ ] Merged manifest contains only the permissions above and one exported component (`MainActivity`), FileProvider not exported.
- [ ] WebView settings match §5.2 and debug WebView inspection is off in release.
- [ ] No `Authorization` string or credential field exists in native source (grep/review); cookie header attachment host-check has tests.
- [ ] `DocumentStore` traversal/filename tests pass; FileProvider path config exposes only `documents/`.
- [ ] HTML-as-PDF download rejected; oversized/insufficient-space/cancel paths leave no staging or DB document.
- [ ] Release APK passes `apkanalyzer`/`aapt2` manifest and permission inspection; backup disabled verified via manifest/resources.

---

## 6. Development Milestones

Each batch is gated: it starts only after the user's instruction and stops with a report. No batch implements scope from a later milestone.

### Milestone M0 / Batch 2 — Foundation, toolchain validation and pure domain core

**Goal:** prove the toolchain builds and lock the data/logic contracts before any feature UI exists.

**Scope**
- Bootstrap Gradle 9.9.4 wrapper in `College-app/` (after approval), `local.properties` (git-ignored), `.gitignore`, `README.md` skeleton.
- Version catalog (`gradle/libs.versions.toml`) and root/app Gradle scripts; minimal `AndroidManifest.xml`, minimal Application class, placeholder `MainActivity` showing a simple Compose text (proves Compose + Material3 + AGP/Kotlin/KSP work).
- Room database skeleton: `DocumentEntity`, `DownloadRecordEntity`, `PageVisitEntity`, DAOs, converters, `AppDatabase` v1, exported schema committed; compile-verify with KSP.
- Pure `domain.model` + `domain.logic` complete for v1 (LinkPolicy, DownloadResolver/DriveResolver, RelativeUrlResolver, DataUrlDecoder, FileNames, ContentDispositionParser, MimeTypes, MagicBytes, CategoryClassifier, UrlRedactor) with JUnit tests and `core-fixtures/` JSON files.
- No WebView, downloads, Library, viewer, History or Settings UI yet.

**Exit criteria**
- `gradlew.bat :app:assembleDebug` succeeds and produces an APK.
- `gradlew.bat :app:testDebugUnitTest` passes all pure-logic tests.
- `gradlew.bat :app:lintDebug` has no errors (warnings triaged).
- Final verified versions recorded; any fallback from §3.5 documented.
- APK manifest inspected (permissions list as planned).

### Milestone M1 / Batch 3 — WebView shell, auth reuse and navigation

**Goal:** the website runs inside the app like a browser, with external/download routing intact.

**Scope**
- `WebViewOwner` retained WebView, `WebsiteScreen`, toolbar (title, progress, back/forward/reload/home, open in browser), bottom navigation shell, error/offline state.
- Hardened WebSettings + `SoetWebViewClient` + `SoetWebChromeClient` (file chooser via SAF, SSL cancel, safe browsing, render-process recovery).
- `LinkPolicy` wired to native routing: site in WebView; Drive/document links into a temporary "download requested" handler stub (or emits event queue for Batch 4); external HTTPS → Custom Tab/browser; `tel:`/`mailto:` intents; blocked schemes.
- Page-visit recording (dedupe, redaction, cap) into Room; History pages UI may be minimal or deferred to Batch 6 while recording works.
- `SoetDownloadListener` present; HTTP requests can be captured into a pending queue/not-yet-downloaded state until Batch 4 (no fake completion).

**Exit criteria**
- Build + lint + previous tests pass; new unit tests for URL redaction/dedupe helpers.
- Runtime (if device/emulator available): website loads, login page reachable, rotation/tab switch preserves page, file chooser opens, external links leave WebView, back behaviour works. If no runtime target: static verification and explicit "runtime unverified" report.

### Milestone M2 / Batch 4 — Native download pipeline, private storage and categorization

**Goal:** downloads actually work end-to-end into private storage with robust failure handling.

**Scope**
- `DocumentStore` (staging/finalize/delete/cleanup/usage/free space) + tests.
- `DownloadCoordinator`, `HttpFileDownloader`, `DownloadWorker`, `DriveInterstitialHandler`, `DownloadNotifier`; Hilt-free worker factory wiring via `AppContainer`.
- Request resolution: Drive, direct, relative, `data:`; `blob:` bridge when WebView supports the message listener.
- Response validation (status/HTML/magic/size/space), SHA-256, duplicate handling, retry/cancel/reconciliation; Room record lifecycle + transactions.
- Snackbar/in-app events and notifications (permission flow); Library list not yet polished (minimal debug/working list allowed only if needed to test, marked temporary; full UI in Batch 5).
- No import or viewer yet.

**Exit criteria**
- Unit tests for resolvers/validators/coordinator logic and storage pass; WorkManager worker test (Robolectric or instrumented if target exists).
- Runtime with device: Drive syllabus PDFs download (test at least several of the 21 known IDs), failures handled (airplane mode, HTML URL, cancel, low space simulated or unit-tested), reload/app restart reconciliation, duplicate detection.
- Without device: build/tests/lint pass; runtime items clearly marked pending.

### Milestone M3 / Batch 5 — Library, offline viewer, sharing and imported documents

**Goal:** users can manage, view, share and import documents entirely offline.

**Scope**
- Library screen: list/cards, search, category chips, favorites, sort, details sheet (rename title, change category, favorite, share, open with, open source, delete), storage usage summary.
- `DocumentViewerScreen` + `PdfViewer` (`PdfRenderer` controller, paging, lazy bitmap cache, zoom, jump-to-page, error states) + `ImageViewer` (downsampling, EXIF rotation, zoom); `FileProvider` + `file_paths.xml`; share/open-with intents.
- `ImportManager` + SAF multi-file picker import, dedupe, progress/result summary.
- Deletion flow cleans file + DB; viewer missing-file/corrupt states.
- Tests: storage, viewer controller logic (where JVM-testable), intent/URI helpers unit-tested; manual runtime viewing/share checks.

**Exit criteria**
- Build/tests/lint pass; release build (`assembleRelease` with debug signing or unsigned as agreed) compiles with R8.
- Runtime: download → Library → open offline in airplane mode; share to another app works; delete removes files; import PDF/image works; imported duplicates handled. Runtime items pending if no device.

### Milestone M4 / Batch 6 — History UI, Settings, hardening, full test pass and release candidate

**Scope**
- History screen (Downloads + Pages tabs) with retry/cancel/remove/clear, source-page link; Settings (Wi-Fi-only, notifications toggle, storage usage, theme, clear browsing data with sign-out warning, clear history, open website in browser, about/privacy, app version).
- Retention/trim behaviour verified; startup sweep verified; final error-message polish and accessibility content descriptions; dark theme.
- Complete unit test suite for all pure logic and storage; static checks (`lintDebug`, release minify); manifest/permission audit; docs updated with build/run instructions and limitations.
- Manual runtime test matrix executed where environment allows; unresolved environment gaps documented.

**Exit criteria**
- All §7 JVM checks green; manual/runtime checklist status recorded; no known crash-level defects; documentation complete; user accepts baseline.

### Milestone M5 (not scheduled) — Optional extensions only on explicit request

- Incoming share-sheet import (`ACTION_SEND`), multi-select share, optional Go core, thumbnails, native notice feed, etc. None are part of v1 and none start without user instruction.

---

## 7. Testing Strategy

### 7.1 Test pyramid and environments

| Level | Runs on | Tooling | What it covers |
|---|---|---|---|
| Pure Kotlin unit tests | JVM (Gradle `test`) | JUnit 4, kotlinx-coroutines-test | All `domain.logic`/`domain.model` functions, URL/Drive/name/MIME/classification rules, utilities with pure logic |
| Storage tests | JVM temp directories | JUnit 4 (plain `java.io`/`java.nio`) | `DocumentStore` staging/finalize/delete/cleanup/usage/free-space; requires `DocumentStore` to accept a base directory instead of `Context` |
| Database/repository tests | JVM + Robolectric (if compatible) or instrumented device | Robolectric / Room in-memory | Entities, converters, DAO queries, transactions, FK `SET NULL`, retention trims |
| Worker/download unit tests | JVM + Robolectric/WorkManager testing or mock web server (optional dep) | JUnit/coroutines-test, WorkManager test helpers | Error mapping, retry decisions, worker finalize/dedupe logic (avoid real network) |
| Static/build checks | Host | Gradle, lint, aapt2/apkanalyzer | Compilation, manifest, permissions, R8, resource issues |
| Compose UI tests (only when runtime target exists) | Device/emulator | Compose UI test (BOM artifacts) | Library filters, details actions, viewer controls, History tabs, Settings confirmations |
| Manual/runtime acceptance | Emulator/device | Scripted checklist | Website interaction, auth (user-provided account only), file chooser, downloads, offline viewing, sharing, rotation, process death |

### 7.2 Pure logic coverage (must be complete in Batch 2)

For every row, tests are table-driven with cases in `src/test/resources/core-fixtures/` where cross-language portability is desired.

| Component | Key cases |
|---|---|
| `LinkPolicy` | site pages (`/`, `/login`, `/student-dashboard`, `/academics`, unknown site path) → WebView; `http` site → upgraded; `http` external → blocked; external HTTPS (university, results, MPOnline, codedcode, wa.me, maps) → external; `mailto:`/`tel:` → system intent; `javascript:`/`file:`/`content:`/`intent:` → blocked; `blob:` allowed only from site page; `data:` routing; Drive view/open/uc → download; file-extension URLs → download; subframe rules |
| `DriveResolver` / `DownloadResolver` | All 21 live Drive IDs → direct URL mapping; `/view`, `/open?id=`, `/uc?id=` variants; query strings; fragments; malformed IDs; non-Drive URLs; relative URL resolution against `https://api.soet.ac.in/`; `data:` base64 and percent-encoded; `canonicalKey` stability |
| `ContentDispositionParser` | `filename="..."`, unquoted tokens, RFC 5987 `filename*=UTF-8''...`, lowercase/uppercase params, duplicates (filename* wins), escaped quotes, unicode filenames, missing header, malformed header |
| `FileNames` | Sanitization, path separators (`/`, `\`), `..`, control chars, leading dots, Windows reserved names, trailing dots/spaces, long names (preserve extension), empty fallback, duplicate whitespace; extension inference from MIME |
| `MimeTypes` / `MagicBytes` | PDF `%PDF-`, PNG, JPEG, GIF, WebP, HTML doctype/tags detection, extension→MIME map, octet-stream correction; PDF claiming HTML rejected |
| `CategoryClassifier` | Imported → IMPORTED; Drive from `/syllabus` → SYLLABUS; announcement from `/announcements` → NOTICE; `exam-timetable.pdf` → EXAM precedence; portal route/upload → PORTAL; external unknown → OTHER; token boundary (`example` vs `exam`) |
| `UrlRedactor` / `RelativeUrlResolver` | Sensitive query keys redacted, fragment stripped, non-sensitive URLs preserved; relative path joining/normalization |
| `DataUrlDecoder` | Base64/percent forms, charset/mediatype parameters, size cap exceeded, invalid payloads |
| `DataUrl`/`LinkPolicy` descriptor for blob | Source page origin requirement, blob URL with query, non-site origin blocked |

### 7.3 Non-logic test policy

- No real network in unit tests except explicitly tagged/skipped optional live checks; no live website dependence in CI-style tests. Drive IDs appear only as data; tests never perform real downloads.
- **No real personal documents** in test resources: fixture PDFs/images are generated tiny synthetic files. Drive IDs from the public site are plain strings from public pages, acceptable in fixtures; do not commit downloaded copyrighted PDFs.
- Each bug fix adds a regression test at the lowest applicable level.
- Database tests must cover: fresh schema creation, unique `sha256` conflict, FK `SET NULL` when document deleted, trimming caps (500 page visits, terminal history), `clearTerminal` leaving active records, startup reconciliation query.
- `DocumentStore` tests must cover: successful staging→finalize, traversal filename, empty file, atomic move failure cleanup, orphan directory cleanup not touching active rows, staging TTL cleanup, usage calculation, delete idempotence.
- Build verification for every batch: `assembleDebug`, `testDebugUnitTest`, `lintDebug`; release `assembleRelease` from Batch 5 onward (or earlier once ProGuard rules exist). Inspect APK with `aapt2 dump permissions`/`badging` or `apkanalyzer`.
- Accessibility smoke checks on Compose screens (content descriptions on icon buttons, touch target sizes) reviewed manually; no separate accessibility test framework planned in v1.

### 7.4 Runtime manual test matrix (executed when emulator/device exists)

| # | Scenario | Expected |
|---|---|---|
| R1 | Fresh install → website loads from `https://soet.ac.in/` | Home renders, no cleartext |
| R2 | Rotate device and switch tabs 3 times | WebView not reloaded; page/scroll state retained |
| R3 | Open existing site navigation pages via menu links | Stay in WebView, titles/back work |
| R4 | Login with email/password (test account provided by user) | Website behaves as in browser; native stores nothing |
| R5 | Google student sign-in | Works or is blocked by Google; no workaround; email path remains usable |
| R6 | Portal file input (profile photo/resume if account allows) | Android document picker opens, selection uploads through website |
| R7 | Tap Drive syllabus link | Native download starts; no Drive page rendered in WebView |
| R8 | Download multiple syllabus PDFs | Saved privately, correct names/sizes, appear in Library, dedupe on repeat |
| R9 | Download failure: airplane mode, 404 URL, HTML-returning URL, cancel mid-transfer | Typed error + retry; no corrupt file/document row; staging cleaned |
| R10 | Kill app during download, reopen | WorkManager resumes/completes or record marked interrupted with retry; no partial Library entry |
| R11 | Open downloaded PDF offline (airplane mode), zoom, scroll pages, jump to page | Works fully offline; memory stable on large PDF |
| R12 | Open downloaded image offline | Correct orientation, zoom, no OOM on large image |
| R13 | Share a document to another app; Open with non-PDF/image | Receiver gets readable private copy via URI grant; no write access |
| R14 | Delete document | Files removed, Library row gone, related history shows deleted, notification cleared |
| R15 | Import PDF + image + duplicate + unsupported type via SAF | Copies stored, duplicate reported, PDF/image view offline, other type opens externally |
| R16 | External links (results, university, MPOnline, WhatsApp, mailto, codedcode) | Open outside WebView; broken redirect site handled by browser; no crash |
| R17 | Settings: Wi-Fi-only, notifications toggle, clear browsing data, clear history, storage usage | Constraints respected; clearing data signs portal out; history cleared without deleting documents |
| R18 | History: failed attempt retry, cancel active, page visit reopen | State transitions correct; tap page opens Website tab at URL |
| R19 | Exported component/security audit on built APK | Only `MainActivity` exported; FileProvider not exported; permissions minimal; debuggable false in release |

Scenarios R4/R6 require a user-provided test account or explicit guidance; they must not be executed with third-party credentials. R2/R7–R18 require an emulator/device, which does not exist yet (see §9).

### 7.5 What cannot be verified yet

- Real portal login/session persistence and authenticated attachment downloads (no test account; Phase 2 confirmed protected APIs return 401 only).
- Google sign-in inside this app's WebView.
- Live announcement attachment downloads (public announcement has zero attachments).
- Real-device performance/memory for PDF rendering and large downloads.
- Exact final behaviour of the site when WebView lacks the blob message listener (older System WebView).
These remain documented as unverified/pending and are re-checked at the appropriate runtime milestone.

---

## 8. Known Website Compatibility Risks

These risks arise from the fact that the website and API are independently maintained and its authenticated/real-time behaviour is only partially observable. None are solved by modifying the website; all mitigations are app-side.

| ID | Risk | Evidence / basis | Likelihood | Impact | App-side mitigation | How/when validated |
|---|---|---|---|---|---|---|
| W-01 | **Google student sign-in blocked in WebView** (`disallowed_useragent`) | Site uses Google Identity Services (`accounts.google.com/gsi/client`); Google blocks OAuth in embedded WebViews | High | Medium — Google students can't sign in in-app; email/password still works | Do not spoof UA or extract tokens; keep GIS iframe/third-party cookies enabled so it works if allowed; show honest limitation where relevant; offer "Open in browser" escape hatch for the site | Runtime R5 with user guidance; check Google's current policy at test time |
| W-02 | **Portal session does not persist across cold start/process death** | SPA keeps JWT only in React memory; persistent session relies on server cookie lifetime (`withCredentials`), not verifiable without account | Medium–High | Medium — user re-authenticates after app kill/restart; WebView restore may show login | Keep WebView retained across tabs/rotation; persist cookies normally; never cache/refresh tokens natively; document as website behaviour | Runtime R4, app kill/reopen test with user account |
| W-03 | **Auth-protected attachment URLs need in-memory Bearer token native code cannot supply** | Site attaches `Authorization: Bearer` to API XHRs; some upload URLs may be gated beyond cookie auth. All public examples are Drive links; no live attachment observed | Medium | Medium — download fails for some signed-in resources while anonymous Drive downloads work | Send WebView cookies + Referer only for site/API hosts; on 401/403 show `UNAUTHORIZED` with "Open source page"; never scrape token. If blocking in practice, future option is website-side public/attachment URL support (requires website-team change, outside app-only scope) | Runtime with real account if available; monitor shipped bundle for attachment URL shape changes |
| W-04 | **Drive download flow changes / interstitial / quota / rate limit** | Drive is a third-party service; large-file virus-scan confirm, download quota warnings (429/HTML), URL scheme changes possible. Verified direct endpoint and interstitial parser design work for 21 IDs today | Medium | High for syllabus downloads | Prefer verified `drive.usercontent.google.com/download?...&confirm=t`; parse confirm form once; detect HTML/JSON and fail with clear `DRIVE_INTERSTITIAL`/`DRIVE_FILE_UNAVAILABLE`; allow opening source link in browser; resolver isolated in pure logic for fast updates | Unit fixture tests + runtime R7/R8 with several real IDs; re-check live endpoint if failures |
| W-05 | **Public syllabus static data changes in format** (e.g., new non-Drive links, HTML anchor text, different domain) | Site team can redeploy SPA anytime; static list currently all `drive.google.com/file/d/<id>/view` | Medium over time | Medium — resolver misses new links; DownloadListener may still catch direct files | Policy covers standard Drive patterns and extension URLs; DownloadListener remains backstop for any response the site marks as download; show helpful error and "Open in browser" for unrecognized links; `LinkPolicy`/resolver kept pure and decoupled | Review site bundle/live pages at each runtime test pass; no contract with site team |
| W-06 | **Announcement attachments remain unobservable / change URL scheme** | Public `/api/announcements` has one item with `attachments: []`; site resolves relative attachment URLs against `api.soet.ac.in` | Medium | Low–Medium for notices downloads | Resolver implements the observed site rule (relative → `api.soet.ac.in`, absolute passthrough), handles cookies for API host; no hard-coded attachment URLs; runtime test when a live attachment exists | Deferred until public attachment appears or user account surfaces one |
| W-07 | **API cold starts/timeouts and availability** | One `/api/announcements` call timed out then succeeded; site copy mentions server starting up | Medium | Low for app (SPA handles its own errors); downloads from API host may stall | Native downloader timeouts + bounded retries with backoff; error messages; no native dependency on announcements API | Unit/worker tests; runtime R9/R10 |
| W-08 | **Auth/JS/UI changes in SPA break WebView assumptions** | Site deploys frequently (e.g., site shell size changed during inspection); login fields/routes remain its own concern | Medium over app lifetime | Low–Medium — WebView adapts automatically if standard web APIs are used; only bridge-dependent `blob:` or policy heuristics affected | Depend only on standard browser features; no selectors/DOM injection; page navigation driven by website; keep `LinkPolicy` simple and fallback-friendly; `blob:` failure message if origin/bridge unavailable | Runtime regression per release; review bundle when the site changes |
| W-09 | **Plain HTTP/www canonical mismatch** | `http://soet.ac.in` and `https://www.soet.ac.in` return 200 without redirect; no HSTS | High (present now) | Medium — insecure load or cookie host mismatch if not handled | Reject/upgrade HTTP main-frame navigation; load `https://soet.ac.in/`; keep `www` in WebView (same registrable domain cookies); no mixed content | Unit tests (`LinkPolicy`), runtime R1 |
| W-10 | **Third-party resources blocked or turnstile/notification scripts fail** | Site loads Google Fonts, cdnjs Font Awesome, Cloudflare Insights, Turnstile (newsletter), Google Maps iframe; networks/firewalls/WebView versions may block them | Medium | Low–Medium — degraded visuals or newsletter form not working; core portal unaffected | Do not block or proxy these requests; WebView best-effort loads them; native UI independent; errors optional | Runtime observation; not blocking app features |
| W-11 | **Google Sign-In/Turnstile third-party cookies policy changes** | WebView third-party cookie handling changes across versions; site's GIS and Turnstile depend on cookies/iframes | Medium | Medium for Google login/newsletter | `setAcceptThirdPartyCookies(true)`, updated System WebView assumed; no native workaround; email login remains | Runtime R5; site's own forms report errors |
| W-12 | **System WebView version lacks features or is outdated** | minSdk 26 devices may have old WebView; `WEB_MESSAGE_LISTENER` not universal; site SPA may require modern JS | Medium on old devices | Low–Medium (blob capture only on newer; site may not render on very old WebView) | Feature-check `WebViewFeature`; graceful "download not supported for this link" for blob on old WebView; no crash; Play/WebView updates expected on real devices; document minimum expectations | Feature checks + runtime on available device |
| W-13 | **Site starts opening downloads in new tabs/popups or changes target behaviour** | Current links use `target="_blank"` (handled without multi-window) and attachment anchors; DownloadListener catches response downloads | Low–Medium | Low – LinkPolicy + DownloadListener cover most; popups disabled intentionally | Keep multi-window disabled and route new-window attempts through policy if we enable custom handling later; test with site revisions | Runtime link checks |
| W-14 | **External destinations fail or redirect weirdly** (e.g., `codedcode.tech` redirect loop, MPOnline availability, social block) | `www.codedcode.tech/society` ↔ apex 301 loop observed; external services outside our control | Medium | Low — handled outside app | Open external links in Custom Tabs/system browser; no probing/download logic on unknown hosts; Activities guarded for absent browsers/apps | Unit policy tests + runtime R16 |
| W-15 | **Drive-linked PDFs turn out encrypted/corrupt or site later links non-PDF files** | Currently all 21 are unencrypted PDFs from headers only (content not downloaded/parsed) | Low | Low–Medium — viewer shows Open with/Share | Viewer error state for password/corrupt PDFs; MIME/extension-based selection; non-PDF types open externally | Runtime R7/R11 with downloaded genuine PDFs |
| W-16 | **Server-side attachment auth uses SameSite/strict cookies that OkHttp's Cookie header doesn't reproduce** | Cookie attributes unobserved without session; WebView CookieManager returns only name/value pairs | Low–Medium | Medium for cookie-only protected files | CookieManager `getCookie(url)` is standard; if request fails with 401/403, show source-page action; cannot fully validate until account test | Runtime R4 + protected download test |

**Risk ownership:** all mitigations are app-side and preserve the independence boundary. Changes that would require website-team action (e.g., public attachment URLs, Supabase/analytics removal) are out of scope and only mentioned as optional future coordination, never as a dependency.

---

## 9. Project, Toolchain and Delivery Risks

| ID | Risk | Basis | Likelihood | Impact | Mitigation / trigger |
|---|---|---|---|---|---|
| P-01 | **AGP 9.5.3 / Gradle 9.9.4 / Kotlin 2.5.0 / KSP 2.3.16 incompatibility** | Versions verified present, never built; AGP 9 built-in Kotlin model changed | Medium | High (blocks build) | First Batch 2 action: minimal scaffold build; fallback matrix in §3.5; escalate to user if fallback needed |
| P-02 | **`compileSdk 36` vs only `android-36.1` installed** | Only platform `android-36.1` present; `sdkmanager` unavailable | Medium | Medium | Try AGP's SDK 36 compile against installed platform; if it requires `platforms;android-36`, request approval to install cmdline-tools/platform 36; do not silently compile against 36.1 unless target semantics preserved |
| P-03 | **No emulator system image/AVD/device** | Phase 1: no system images, AVDs, `adb devices` empty | High (present) | High for runtime features (WebView, PDF rendering, sharing) | JVM tests + build/lint now; request approval to install cmdline-tools + one system image + create AVD, or connect physical device before M1 runtime checks; report runtime items as pending until then |
| P-04 | **Gradle not installed / wrapper bootstrap download** | No `~/.gradle` wrapper/cache; Gradle 9.9.4 zip ~135 MB | High (present) | Low–Medium | Request user approval (Batch 1/Phase 3 still pending) to download Gradle into temp, verify SHA-256, run wrapper task; commit wrapper files; distribution cached afterward |
| P-05 | **Manual DI/worker wiring bugs** (WorkManager `CoroutineWorker` needs no-arg constructor or factory) | No Hilt; custom `WorkerFactory` must provide dependencies | Medium | Medium | Use `Configuration.Provider` on `SoetConnectApp` returning custom `WorkerFactory` that pulls from `AppContainer`; add worker construction test; keep worker input data minimal (recordId) and read state from DB/AppContainer |
| P-06 | **Robolectric/Room testing compatibility with SDK 36 and newer libs** | Robolectric 4.18.1 stable, SDK 36 support not verified; KSP uncertain | Medium | Low–Medium | If Robolectric/Room tests fail on JVM, rely on pure logic + storage JVM tests, and move DB tests to instrumented once emulator exists; no release feature depends on Robolectric at runtime |
| P-07 | **WorkManager + foreground service restrictions on Android 14–16** | `dataSync` foreground service time limits; notification permission optional; OEM battery killers | Medium | Medium | Keep foreground use only for active transfer; cancel/restart via WorkManager; `setForeground` failure handled by failing/retrying gracefully; downloads resumable by retry (no range resume v1); document limitations |
| P-08 | **Large PDFs cause OOM/jank in native viewer** | Some syllabus PDFs up to 11.3 MB, potentially many pages; bitmap memory high | Medium | Medium | Lazy page rendering, page LRU, scaled bitmaps, single-thread renderer, decode error handling; runtime test large real PDFs on device; consider page count/size guards |
| P-09 | **FileProvider/FileUriExposed or MIME mismatch when sharing** | Sharing arbitrary imported types; providers require exact authority/config | Low | Medium | `file_paths.xml` unit/manifest check; fallback `application/octet-stream`; runtime R13 with PDF/image/other |
| P-10 | **R8/minification breaks Room/OkHttp/WorkManager reflection** | Release minify enabled later | Medium | Medium | Add and test ProGuard keep rules; build release at M3/M4; smoke-install release build when device available |
| P-11 | **State restoration/process death bugs** | Retained WebView + Room + WorkManager cross-lifecycle state | Medium | Medium | Keep persistence in Room/WorkManager only; `SavedStateHandle` for viewer page index; startup reconciliation; runtime kill tests |
| P-12 | **Scope creep into website features** (native notices, portal UI, Go, share-into-app) | Tempting extensions | Medium | Medium (time, coupling) | Phase 3/4 explicit out-of-scope list; M5 only on request; each batch has defined exit criteria |
| P-13 | **Dependency drift / supply chain** | Version catalog updates | Low | Low–Medium | Pin all versions in catalog; no dynamic versions (`+`); verify new deps manually; minimal dependency list |
| P-14 | **Unrelated repo changes accidentally touched** | Parent repo has untracked/modified `AutoScale-Notify/` and submodule-like entries | Low | High (data loss in other project) | Only modify paths under `College-app/`; check `git status` scope before/after each batch; never reset/clean whole repo |
| P-15 | **User decisions pending block scope** | App id/name/minSdk/tabs, sizes, import behaviour, Go, Gradle download/device approvals unconfirmed | High until answered | Medium | Record proposed defaults in §10; if user does not answer, stop before actions needing approval (tool downloads, irreversible file choices); use safe defaults only where explicitly allowed |

---

## 10. Decisions Needed Before or At Batch 2

| # | Decision | Proposed default | Why it matters |
|---|---|---|---|
| D1 | App identity and platform baseline | Name **SOET Connect**, applicationId/namespace `in.ac.soet.connect`, minSdk **26**, compile/targetSdk **36**, 4 bottom tabs (**Website, Library, History, Settings**) | Cannot create Gradle/manifest files without a package/applicationId; changing later is disruptive |
| D2 | Approve downloading **Gradle 9.9.4** to bootstrap the wrapper | Download distribution to temp, verify checksum, generate `gradlew`/wrapper in `College-app/` | No Gradle exists on the machine; builds are impossible without this (135 MB download) |
| D3 | Approve runtime test setup | Install `cmdline-tools` + one emulator system image and create an AVD (WHPX available), or connect a physical Android device | Required for WebView/login/download/viewer runtime verification; not required for Batch 2 build/tests |
| D4 | Domain logic language | Pure Kotlin in v1; no Go/NDK/`gomobile`; keep `CoreRules` seam and shared fixtures | Avoids NDK/system-image-class downloads and extra build complexity |
| D5 | Import behaviour | SAF multi-file picker import only; incoming Android share-sheet import deferred | Keeps exported surface minimal in v1 |
| D6 | Document limits | 250 MB max per document; 50 MB free-space reserve; history caps 1,000 downloads / 500 page visits | Prevents storage exhaustion; constant in code (not user setting) |
| D7 | Folder checksum / repository hygiene | Keep `College-app/` self-contained; only touch paths under it; `local.properties` and generated files ignored | Protects unrelated `AutoScale-Notify/` work in parent repo |

If the user does not answer a question, Batch 2 will stop before actions requiring explicit approval (notably D2 and any tool installs). Defaults D1, D4–D6 are used for planning only until confirmed.

### 10.1 Explicitly unknown facts (not assumed)

- Final compatible AGP/Kotlin/KSP/Compose matrix and SDK 36 compile behaviour on the installed `android-36.1` platform.
- Whether the portal session cookie outlives a cold start, and the exact cookie attributes (requires real account).
- Whether any signed-in-only attachments demand Bearer tokens beyond cookies (requires real account).
- Whether Google Identity Services works in the app's WebView on the target device (runtime test).
- Shape/URLs of announcement attachments when the first public attachment is published.
- Real-device PDF viewer memory/performance and download throughput.
- Whether Compose BOM 2026.12.00/AGP 9 work with Compose compiler plugin 2.5.0 without extra configuration (compile test).

---

## 11. Exact Next Steps for Batch 2

Batch 2 is **not** started by this document. When instructed to proceed, execute in this order and stop at the first approval gate:

### 0. Preconditions (ask user if not already answered in the Batch 2 instruction)
- Confirm D1 (identity/baseline), D2 (Gradle download), D4–D6 (defaults); confirm or defer D3 (device/AVD).
- Check `git status` scope; confirm `College-app/` still contains only `docs/` and `AutoScale-Notify/` is untouched.
- Re-check `gradle-9.9.4-bin.zip` reachability/checksum if time has passed.

### 1. Bootstrap Gradle wrapper (after D2 approval)
- Download `https://services.gradle.org/distributions/gradle-9.9.4-bin.zip` to `C:\Users\piyus\AppData\Local\Temp\opencode\gradle-bootstrap\`; verify SHA-256 against Gradle's published checksum for 9.9.4; extract to temp.
- Run its `bin\gradle.bat wrapper --gradle-version 9.9.4 --distribution-type bin` in `College-app/` to generate `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties` (with distribution SHA-256).
- Verify `.\gradlew.bat --version` reports Gradle 9.9.4 on JDK 21.
- Create `.gitignore` and `local.properties` (`sdk.dir=C\:\\Users\\piyus\\AppData\\Local\\Android\\Sdk`; never commit).

### 2. Create minimal Gradle project skeleton
- `settings.gradle.kts` (`pluginManagement` repositories `google()`, `mavenCentral()`, `gradlePluginPortal()`; `dependencyResolutionManagement` `FAIL_ON_PROJECT_REPOS`; `include(":app")`).
- `gradle/libs.versions.toml` with §3 versions + plugin aliases.
- Root `build.gradle.kts` (plugins `android.application`, `kotlin.android`/AGP 9 built-in arrangement, `kotlin.plugin.compose`, `ksp` apply false), `gradle.properties` (AndroidX, non-transitive R, appropriate JVM args e.g. `-Xmx2g`, Kotlin code style), placeholder `README.md` with build instructions and independence note.
- `app/build.gradle.kts`: namespace/applicationId `in.ac.soet.connect`, compileSdk/targetSdk 36, minSdk 26, Java/Kotlin 17, Compose enabled, dependencies from §3 (Compose, activity, navigation, lifecycle, core-ktx, browser, webkit, room, work, datastore, okhttp; tests JUnit/coroutines-test).
- Minimal `app/src/main/AndroidManifest.xml` with only the planned permissions (add `POST_NOTIFICATIONS`/foreground later when used; manifest entries can be added in the milestone that needs them, or all planned at once if clear), application label, `usesCleartextTraffic="false"`, `allowBackup="false"`; minimal `SoetConnectApp`, placeholder `MainActivity` with a single Material3 text; basic theme/strings.
- **Milestone check:** `.\gradlew.bat :app:assembleDebug`. If AGP/Kotlin/KSP/compileSdk issues occur, diagnose and apply the smallest §3.5 fallback; if a fallback requires installing SDK components/tool downloads, stop and request approval. Record resolved dependency versions.

### 3. Add Room database skeleton and verify KSP
- Add entities (`DocumentEntity`, `DownloadRecordEntity`, `PageVisitEntity` per Phase 3 §12, including `canonical_key`, `relative_path`, FK `ON DELETE SET NULL`, indices), converters, DAOs (minimal queries required by schema layer), `AppDatabase` version 1 with `exportSchema = true` and schema directory configured in `app/build.gradle.kts` (e.g. `app/schemas`).
- Ensure Room `room-compiler` runs through KSP against Kotlin 2.5.0. If KSP pairing fails, follow §3.5 fallback and document.
- **Milestone check:** `.\gradlew.bat :app:assembleDebug` (KSP generates `AppDatabase_Impl`; schema JSON appears).
- Keep Room entity/DAO code free of UI.

### 4. Implement pure domain model and logic + tests
- Add `domain.model` and `domain.logic` classes with no Android imports: LinkPolicy, DownloadResolver/DriveResolver, RelativeUrlResolver, DataUrlDecoder, FileNames, ContentDispositionParser, MimeTypes, MagicBytes, CategoryClassifier, UrlRedactor (and `canonicalKey` helper).
- Add unit tests + `src/test/resources/core-fixtures/*.json` covering §7.2; include all 21 Drive IDs from Phase 2 (strings only) and synthetic/edge cases; no live network.
- **Milestone check:** `.\gradlew.bat :app:testDebugUnitTest` green.

### 5. Static quality checks and final Batch 2 verification
- Run `.\gradlew.bat :app:lintDebug`; address errors and triage warnings (baseline only if justified and documented, prefer fixes).
- Inspect `app/build/outputs/apk/debug/app-debug.apk` with `aapt2 dump badging/permissions` or `apkanalyzer` (SDK build-tools present); verify package, min/target SDK, permissions, label.
- Confirm no unintended files outside `College-app/`; `git status` shows only intended new project files (plus pre-existing unrelated parent-repo changes untouched).

### 6. Batch 2 report and stop
- Report: toolchain versions actually resolved; build/test/lint/APK results; deviated fallbacks; files added; remaining unverified items (everything requiring device/account); ask for next instruction (Batch 3: WebView shell) or any needed decisions (device/AVD setup).
- Do not start WebView/download/viewer implementation in Batch 2; do not install system images/AVD unless separately approved (or unless the Batch 2 instruction explicitly extends scope to device setup).

### 7. Batch 2 explicit non-goals
- No full UI beyond placeholder; no WebView screen; no DownloadWorker; no PdfRenderer/viewer; no sharing/import screens; no Go/NDK; no release keystore; no website changes; no server/backend code.

---

## 12. Deliverables of Phase 4

- This document only: `docs/phase-4-project-plan.md` (**new**).
- No application code, Gradle files, wrapper, manifest, resources, dependency downloads or builds were created or run in Phase 4.
- Existing docs (`batch-1-analysis-and-plan.md`, `phase-2-website-inspection.md`, `phase-3-architecture.md`) and unrelated repository files were not modified.

**Stop here and wait for the next instruction (expected: Batch 2).**




