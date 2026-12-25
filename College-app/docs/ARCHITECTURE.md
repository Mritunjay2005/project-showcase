# SOET Connect — Architecture (As Implemented, Batch 10)

> **Affiliation notice:** SOET Connect is an independent Android project for viewing the publicly accessible `https://soet.ac.in/` website and managing documents saved from it. No official affiliation with, endorsement by, or operation by the School of Engineering & Technology (SOET), Samrat Vikramaditya Vishwavidyalaya, Ujjain, or the website operator is claimed unless explicit written permission is obtained. This document describes the software architecture only and is not legal advice.

This is the as-built architecture after Batch 9. The older `docs/phase-3-architecture.md` is the pre-implementation design baseline and contains planned items that were later changed or deferred; where they differ, this document and `docs/AI_HANDOFF.md` reflect the implemented app.

## 1. System Overview

- **Platform:** native Android application, single `:app` Gradle module, Kotlin + Jetpack Compose Material 3.
- **Identity:** application ID/namespace `in.ac.soet.connect`; app label `SOET Connect`; minSdk 26, targetSdk 36, compileSdk 36.1; version `1.0.0` (versionCode 1).
- **Primary purpose:** display the live college website in an Android WebView using the website's own authentication; save document links natively into app-private storage; provide a native library, category editing, download history, SAF import, offline preview and Android sharing.
- **No backend:** no Firebase, cloud sync, analytics SDK or separate account system. All document metadata and files stay on the device.
- **Ads:** Google Mobile Ads SDK is present for a native app-shell banner only, using official test IDs; production ads are disabled and blocked on external prerequisites (see §8).

### High-level flow

```text
MainActivity (single Activity, Compose)
  ├── Website tab ──► WebsiteViewModel
  │                      └── retained Android WebView (application context)
  │                             ├── WebsiteClient / LinkPolicy (approved domains, intents)
  │                             ├── DownloadListener ──► DownloadCoordinator ──► WorkManager
  │                             └── CookieManager (website-owned session, flushed on lifecycle)
  ├── Library tab ──► LibraryViewModel ──► DocumentRepository ──► Room / DocumentStore
  │                      ├── ImportManager (SAF) ──► DocumentStore / Room
  │                      └── open viewer ──► DocumentViewerViewModel ──► DocumentPreviewLoader
  ├── History tab ──► DownloadHistoryViewModel ──► DownloadRepository ──► Room + file checks
  ├── DocumentViewer overlay ──► PDF/image/CSV/XLSX/DOCX/ODT/TXT renderers + DocumentSharingManager
  └── Settings tab ──► placeholder with independent-project disclaimer
```

## 2. Packages and Responsibilities

| Package / file | Responsibility |
|---|---|
| `SoetConnectApp` | Application entry point; creates `AppContainer`; ensures storage directories; starts process-wide AdMob initialization. |
| `AppContainer` | Manual dependency injection: `AppStorage`, Room v3 database and migrations, `DocumentStore`, repositories, `ImportManager`, `HttpFileDownloader`, `DownloadCoordinator`, `DocumentSharingManager`, and startup download reconciliation. |
| `MainActivity` | Single activity; Activity-scoped ViewModels (`Website`, `Library`, `DownloadHistory`, `DocumentViewer`, `AdDisplay`); WebView lifecycle hooks; cookie flush on `onStop`; download Toast collection; Compose content. |
| `website/` | `WebsiteViewModel` (retained WebView owner, settings, cookies, navigation/error handling, download listener, external intents), `WebsiteScreen`, `LinkPolicy` + `ApprovedDomains` (pure navigation/security routing), UI/config models. |
| `downloads/` | `DownloadResolver`/`DriveResolver`/`DriveInterstitialHandler`/`DownloadHeadersPolicy`, `ContentDispositionParser`, `FileNames`, `MimeTypes`, `MagicBytes`, `DownloadValidator`, `HttpFileDownloader`, `DownloadCoordinator`, `DownloadWorker`, `DownloadRepository`, History UI/ViewModel/mapping, `DownloadStatusBanner`, error strings mapping. |
| `storage/` | `AppStorage` (`filesDir/documents` + `.staging`) and `DocumentStore` (staging, finalization, resolution, deletion, usage, cleanup, path/filename guards). |
| `documents/` | `DocumentCategory`, `DocumentOrigin`, `CategoryClassifier`, `DocumentRepository`, `LibraryModels` (`LibraryDocument`, `LibraryQuery`, formatting), `ImportSource`/`ContentResolverImportSource`/`ImportProviderLabels`, `ImportManager`, `LibraryViewModel`, `LibraryScreen`. |
| `database/` | Room v3 `SoetDatabase`, entities, converters, `DocumentDao` and `DownloadRecordDao` (guarded state transitions, Flows, transactional completion). |
| `viewer/` | `ViewerModels`/`ViewerLimits`, `DocumentPreviewLoader`, `DocumentViewerViewModel`, `PdfRendererController`, `AndroidImageLoader`, `TextFileReader`, `CsvParser`, `XmlSupport`, `XlsxParser`, `DocxOdtParser`, `DocumentViewerScreen`. |
| `sharing/` | `ShareFilePolicy` (committed-file validation) and `DocumentSharingManager` (FileProvider `content://` Sharesheet/Open-with choosers with temporary grants). |
| `navigation/` | `AppDestination`, `SoetConnectNavHost`, `MainScreen` (top bar, 4 tabs, bottom navigation, credits footer, policy-gated banner, viewer overlay/back handling). |
| `ui/` | Developer credits constants, shared category labels, reusable loading/error/placeholder components, Material 3 light/dark theme. |
| `ads/` | `AdMobConfig` (test IDs, disabled production placeholders, fail-closed validation), `AdBannerPolicy`, `AdDisplayViewModel`, `AdMobInitializer`, `AdMobBanner`. |
| `res/xml/` | `file_paths.xml` (FileProvider exposes only `files-path/documents/`) and `data_extraction_rules.xml` (exclude all domains from backup/transfer). |

## 3. Website and Authentication

- `WebsiteViewModel` owns one retained WebView created with the application context; the `SwipeRefreshLayout` container binds/unbinds it when switching tabs or handling configuration changes.
- Authentication remains entirely website-owned. Native code does not capture credentials, read cookies for auth decisions, store a logged-in flag, inject scripts/DOM, or handle tokens/JWT.
- WebSettings: JavaScript, DOM storage and legacy database are enabled for the live site; file/content access, file-URL cross-access, mixed content, multiple windows and release WebView debugging are disabled; Safe Browsing is enabled. There is no JavaScript bridge, `shouldInterceptRequest`, or URL/JS injection.
- Cookies use the default persistent CookieManager jar with third-party cookies intentionally enabled for site auth/embedded content. Cookies are flushed on main-frame page finish, on `onStop`, before destroying a crashed WebView, and in `onCleared`.
- SSL errors always call `handler.cancel()`; there is no certificate bypass.
- `LinkPolicy` uses an exact approved-host registry: college/university/auth pages stay in the WebView; MPOnline, Google Drive/PDF links, WhatsApp/Maps/social links, unknown external HTTPS hosts, and `tel:`/`mailto:`/`sms:` intents route safely through the system browser or validated system intents. Unsafe schemes, embedded credentials, malformed URLs, non-HTTPS external links and unsafe intents are blocked.
- Website content updates automatically because the WebView loads the live site; no website changes or scraping are performed.

## 4. Downloads and Storage

### Download pipeline

1. `LinkPolicy` and the WebView `DownloadListener` route supported document links to `DownloadCoordinator`.
2. `DownloadResolver` validates the URL/host/scheme and resolves Google Drive links/interstitials to a direct HTTPS endpoint.
3. `DownloadCoordinator` deduplicates active/completed downloads (canonical key; completed dedupe verifies file existence and size) and enqueues unique WorkManager work (`download-<recordId>`, network-connected constraint).
4. `DownloadWorker` runs `HttpFileDownloader`:
   - HTTPS-only via an OkHttp network interceptor; no cookie jar and no `Authorization` header.
   - WebView cookies and `Referer` are limited to site hosts and stripped on host change/non-HTTPS.
   - Streams in 64 KiB chunks to `.staging/<recordId>.part` with SHA-256.
   - Enforces a 250 MiB per-file cap and a 50 MiB free-space reserve.
   - Rejects HTML/JSON/XML/SVG/other non-document responses and validates MIME/magic bytes/ZIP structure/filename.
   - Retryable network/HTTP failures retry up to 2 times (3 total attempts); cancellation and terminal failures clean staging.
5. On success, `DownloadValidator` output is finalized atomically to `filesDir/documents/<documentId>/<fileName>`, classified, and recorded in Room in a transaction. Duplicate SHA-256 content links to the existing library document rather than storing a second copy.
6. Startup reconciliation in `AppContainer` checks stale active records against WorkManager and cleans inactive/stale staging files.

### Storage layout and integrity

- Documents: app-private `filesDir/documents/<documentId>/<fileName>` (immutable committed files).
- Staging: `filesDir/documents/.staging/<recordId>.part` (excluded from resolution and usage accounting).
- `DocumentStore` enforces canonical path containment, validates identifiers, rejects hidden/unsafe file names and pre-existing document directories during finalization, and cleans up the new document directory on finalization failure.
- No external storage permissions are requested. `allowBackup=false`, `fullBackupContent=false`, and `dataExtractionRules` exclude all app data from cloud backup and device transfer.

## 5. Database (Room v3)

Entities: `documents`, `download_records`, `page_visits`. Exported schemas are in `app/schemas/in.ac.soet.connect.database.SoetDatabase/{1,2,3}.json`.

- `MIGRATION_1_2`: normalizes legacy category names with no schema change.
- `MIGRATION_2_3`: adds nullable import provenance columns (`import_source_uri`, `import_provider`, `import_provider_label`, `import_display_name`, `import_last_modified`).
- No destructive migration is configured.
- Download record states are `QUEUED → DOWNLOADING → COMPLETED | FAILED | CANCELLED`; DAO updates are guarded by expected status to avoid invalid terminal transitions. Deleting a library document keeps history records via `document_id` `ON DELETE SET NULL` and removes the private file directory.
- `page_visits` exists in the schema but has no writer in the current app.
- `DownloadException.detail` is the only persisted free-form error detail; internal error-code names are not shown as user-facing detail text.

## 6. Library, Categorization and Import

- **Categories:** `SYLLABUS`, `RESULTS`, `FEE_RECEIPTS`, `ADMIT_CARDS`, `ACADEMIC_DOCUMENTS`, `NOTICES`, `TIMETABLES`, `ASSIGNMENTS`, `OTHER`.
- `CategoryClassifier` runs once at document creation using file name/MIME, then (for downloads only) source URL/page/title metadata. It never reads file contents and does not invent semester/year/subject fields. Manual category changes persist and are never overwritten by reclassification.
- `LibraryQuery` provides pure Kotlin multi-term search, category filtering and newest/oldest/name/largest sorting; formatting helpers render sizes and dates.
- **Import:** the Library Import button launches the SAF multi-document picker (`*/*` intentionally broad, no storage permission). `ImportManager` reads provider metadata (`DISPLAY_NAME`, `SIZE`, MIME, last-modified, provider label/authority), copies in 64 KiB chunks to staging with size/free-space checks, hashes SHA-256, validates with the shared download validator, deduplicates by SHA-256, finalizes atomically, classifies from filename/MIME, and inserts as `DocumentOrigin.IMPORT` with no download record. Import source URIs are provenance only; no persistable URI permission is retained. Identical display names with different contents coexist under separate document IDs.

## 7. Offline Viewer and Sharing

`DocumentPreviewLoader` resolves only committed private files through `DocumentStore`, verifies the library row, existence and exact byte size, and maps failures to typed viewer error states. Formats:

- **PDF:** platform `PdfRenderer` owned by `PdfRendererController` on a dedicated single-thread executor; lazy page count, bounded render dimensions (1600 × 3000 max), 24 MiB byte-bounded LRU bitmap cache, pages closed after render, prev/next/jump/zoom/pan; failed render bitmaps and controller-owned cache bitmaps are recycled on failure/close.
- **Images:** bounds-first `BitmapFactory` decode with power-of-two downsampling (max 2048 px), platform `ExifInterface` rotation, zoom/pan; decoded bitmap is owned/recycled by the image viewer.
- **CSV/XLSX:** bounded read-only tables (250 rows × 24 columns, 4096 chars/cell); XLSX previews the first worksheet only; XML/ZIP parsing disables DOCTYPE/external entities and enforces entry/size/string caps.
- **DOCX/ODT/TXT:** bounded selectable text extraction (max 200,000 chars, 4 MiB input) with truncation notice; ODT annotations/tracked changes are skipped.
- **Fallback:** unsupported/corrupt/too-large/missing files show typed error details with Share/Open-with; a successful preview marks `last_opened_at` and increments `open_count`. Detailed metadata is shown in a viewer details dialog.

Sharing uses a non-exported `androidx.core.content.FileProvider` (`${applicationId}.fileprovider`, `grantUriPermissions=true`) whose `file_paths.xml` exposes only `files-path/documents/`. `ShareFilePolicy` requires an existing, non-empty committed file whose canonical path exactly matches `documents/<documentId>/<fileName>`, rejecting staging, hidden/traversal/outside paths. `DocumentSharingManager` creates `content://` URIs and sends `ACTION_SEND`/`ACTION_VIEW` choosers with `ClipData` and temporary read grants; no private paths or `file://` URIs are exposed and no persistable grants are requested.

## 8. Native Shell: Credits and Ads

- **Developer credits:** fixed, read-only native Compose footer (`Created by Mritunjay Tiwari`, `Support / piyushmritunjay@gmail.com`) displayed above the bottom navigation on top-level tabs and at the bottom of the viewer. It is never injected into WebView/website content. Tapping the email launches an `ACTION_SENDTO` `mailto:` intent with a no-email-app fallback Toast.
- **Ads:** official Google Mobile Ads SDK `play-services-ads:25.6.0` provides a small anchored adaptive native banner in `MainScreen.bottomBar`, ordered above the credits footer and bottom navigation with 8 dp non-clickable separation. It is outside the WebView and never injected into website content. One `AdView`/request per lifecycle, lifecycle pause/resume/destroy, adaptive height reserved while loading, banner removed on load/init failure with no retry. `AdBannerPolicy` hides the banner while the viewer is open or any download is queued/downloading; initial state is hidden/fail-closed.
- **Ad configuration:** `AdMobConfig` uses Google's official demo app/banner IDs in development; production placeholders are rejected and `PRODUCTION_ADS_ENABLED = false`. **Both debug and release artifacts currently use demo/test IDs and do not request live production ads.** Production activation is blocked on real IDs, written permission to monetize framed website content, privacy policy + in-app link, UMP consent/privacy options implementation and Play declarations (see `docs/GOOGLE_PLAY_READINESS.md`).

## 9. Threading and Lifecycle

- Main thread: Compose UI and WebView operations.
- Room/WorkManager/OkHttp handle their own background execution; `LibraryViewModel` runs repository mutations on `Dispatchers.IO` and maps exceptions to typed failure events; `DownloadHistoryViewModel` maps file checks on IO; viewer parsing/decoding runs on `Dispatchers.IO`/dedicated PDF executor.
- WebView resume/pause is driven from Activity lifecycle (`onResume`/`onPause`); cookies flush in `onStop`; `onCleared` destroys the WebView. `WebsiteViewModel` uses application context for the retained WebView and unbinds its container to avoid leaking the Activity.
- `MainActivity` declares `configChanges` for orientation/screen size/keyboard hidden and `adjustResize`; Compose handles edge-to-edge and IME insets.

## 10. Security and Privacy Decisions

- **App-layer encryption (Keystore + AES-GCM) is not used for v1.** Academic documents live in app-private storage with backup/transfer disabled, no storage permissions, temporary sharing grants and platform file-based encryption. App-layer encryption would add key-invalidation/data-loss, migration and streaming/random-access complexity without a concrete threat reduction for this design. Revisit if credentials/tokens, cloud backup/export or a stronger threat model are introduced.
- **Go/NDK/gomobile is not used for v1.** Validation and bounded parsers are implemented and unit-tested in Kotlin; Android-specific components must remain Kotlin. No measured portable compute gap justifies NDK/JNI/APK overhead. Revisit only for a concrete benchmarked portable workload.
- **Sensitive logging:** main Kotlin sources contain no `android.util.Log`, `println`, `printStackTrace`, `System.out` or `System.err`; static tests enforce this and the manifest/WebView hardening flags.
- Detailed data flows and policy disclosures are in `docs/PRIVACY_AND_SECURITY.md`.

## 11. Known Architectural Limitations

See `docs/KNOWN_LIMITATIONS.md` for the full list. Key ones:

- Whether authenticated pages, downloads and imports work end-to-end on a real device with a real account is **not runtime-verified** (no device/emulator/test account in the build environment).
- Fee/enrolment links go to MPOnline in the external browser; there is no native MPOnline payment/receipt flow and receipt support depends on whether the website exposes a downloadable receipt link.
- Settings, clear browsing data, file-chooser upload, foreground notifications, history retry/cancel/clear actions, share-sheet import and UMP consent/privacy-options UI are deferred.
- Release artifacts are unsigned and use AdMob demo IDs; release signing and production configuration are manual steps documented in `docs/BUILD_AND_RELEASE.md` and `docs/GOOGLE_PLAY_READINESS.md`.
