# SOET Connect — Known Limitations and Deferred Work (Batch 10)

This document lists the known limitations of the app as built at the end of Batch 10. It is not a list of approvals; see `docs/GOOGLE_PLAY_READINESS.md` for production blockers.

## 1. Validation Environment Limitations

- **No device/emulator runtime verification:** the build environment had no connected Android device (`adb devices` empty), no emulator system image/AVD, and no authenticated website test account. The 15-step manual workflow (launch, website, login, downloads, fee receipt, library, categorization, category edit, history, SAF import, offline view, share, delete, network failure) is therefore **not runtime-verified**. Only build, JVM unit/static tests, lint, APK/manifest inspection and unauthenticated live HTTPS reachability checks were performed in Batch 10.
- **No instrumentation/UI tests:** there is no `src/androidTest` source set. JVM tests cover pure logic, repositories with fakes, parser/validation logic and static configuration/wiring, not Compose UI interactions, Android framework rendering, WebView, SAF, FileProvider, Room on-device migrations, WorkManager scheduling or AdMob serving.
- **Unit tests run for the debug variant only:** the project configures `:app:testDebugUnitTest`; there is no `testReleaseUnitTest` task. `lintRelease` was run separately.
- **Unauthenticated live checks only:** homepage/login/register and API root returned HTTP 200 on 2026-12-25; authenticated portal pages, attachments and downloads were not exercised. No credentials/registration were used.

## 2. Release and Production Readiness Limitations

- **Release artifacts are unsigned:** `app-release-unsigned.apk` and `app-release.aab` are built but not signed. They cannot be installed as release APKs or uploaded to Play until a real upload key is configured per `docs/BUILD_AND_RELEASE.md`. The debug APK is debug-signed only.
- **Production ads disabled:** `PRODUCTION_ADS_ENABLED = false`, production IDs are placeholders, and both debug/release artifacts currently use Google's official demo/test ad IDs. Release artifacts must not be published as a monetized release in this state.
- **Third-party monetization permission absent:** there is no written permission in the repo from the owner/operator of `soet.ac.in` covering in-app framing/display and ad monetization; this is a release blocker.
- **Privacy policy and consent not implemented:** no hosted privacy policy URL, no in-app privacy-policy screen/link, and no UMP `requestConsentInfoUpdate`/`loadAndShowConsentFormIfRequired`/`canRequestAds`/privacy-options/US-state/TFUA handling. Ads initialization is not consent-gated yet. See `docs/GOOGLE_PLAY_READINESS.md`.
- **Play Console setup not done:** no AdMob account/real IDs/`app-ads.txt`, no Play listing/assets/Data safety/Ads/target-audience/content-rating submissions, and no Google/Play approval is claimed.
- **R8/minification disabled:** release builds use `isMinifyEnabled = false`; `proguard-rules.pro` is explanatory only. No release shrinking/resource-shrinking verification has been done.
- **No store assets:** app icon exists for the project, but Play screenshots, feature graphic, short/full description and listing metadata are not prepared in this repository. Any listing must avoid claiming official institutional affiliation without permission.
- **Versioning:** current `versionCode = 1`, `versionName = "1.0.0"`; increment before each Play upload.

## 3. Website and Authentication Limitations

- Website login, registration, portal roles and sessions are entirely website-owned. Google sign-in inside WebView may be blocked by Google (`disallowed_useragent`); no workaround is implemented. Fallback is website email/password login or "Open in browser"; browser sessions do not transfer to the WebView.
- The live site is an independently maintained SPA and can change without notice. Website updates load automatically in WebView, but routing/selector assumptions (e.g., download links, Drive links) can break.
- The full-reload/process-death session may end depending on the website's cookie lifetime (the site's SPA token lives in React memory); no workaround.
- External portals (MPOnline fees/counselling, university/result sites, Drive, social/WhatsApp/AICTE links) open outside the app controlled environment and can break, redirect or require separate login.
- Auth-protected download URLs requiring an in-memory Bearer token cannot be downloaded natively; they fail with 401/403/typed error and the user can open the source page.
- No file chooser for website uploads (`onShowFileChooser` not implemented).
- No page-visit history writer (`page_visits` table exists but is unused).
- No blob/data download bridge; live bundle inspection found no blob flow.
- No Custom Tabs dependency; external links use system browser. No `onReceivedTitle` toolbar title, JS dialog wrappers, explicit permission/geolocation denial, process-death state restore, or automatic renderer-crash reload (manual Retry).
- No "Clear browsing data" UI; logout is via the website.

## 4. Downloads and History Limitations

- **Fee receipt:** the app has no native MPOnline/payment/receipt flow. Fee/enrolment links lead to external MPOnline in the system browser; a fee receipt can be downloaded through the app only if the website itself exposes a downloadable receipt document link. Website support for receipt download and the end-to-end receipt flow were not runtime-verified.
- Fixed allowlist for documents; HTML/JSON/XML/SVG and unsupported types are rejected. Max 250 MiB per file and 50 MiB free-space reserve.
- Drive resolution handles known `/view`, `/open`, `/uc`, `/download` and one bounded confirm-form interstitial; Drive flow changes, quotas, HTML interstitials or large-file virus-scan warnings may fail or need browser fallback.
- History tab is read-only: no per-download retry/cancel/clear-history controls (`resetForRetry` exists unwired). It shows one timestamp per record (completion time for completed records, last update otherwise), not separate start/completion timestamps.
- No foreground-service progress notifications or notification-open viewer entry.
- Background/process-death retry and WorkManager behavior are device-unverified. Startup reconciliation marks inactive active records `FAILED(INTERRUPTED)` and cleans staging.
- Live large-file Drive interstitial and authenticated attachments were not runtime-tested.

## 5. Library, Categorization and Import Limitations

- Automatic categorization is metadata-only, one-time at creation, heuristic, and never reads document content or invents semester/year/subject fields. Manual category changes persist and are not overwritten.
- Rename edits the display `title` only; immutable stored file name/path remains `.fileName` (shown in details when different).
- Delete removes the Room row first and best-effort removes `documents/<id>/`; a filesystem deletion failure could leave an orphan directory (no general orphan sweep yet). Download history snapshots remain with `document_id = NULL`.
- Import uses SAF multi-pick only; share-sheet import target is not implemented. Imports copy immediately into private storage with the same allowlist/limits as downloads; no persistable URI permission is kept. Provider metadata (`DISPLAY_NAME`, `SIZE`, last-modified, provider label/authority) is best-effort; providers that reject columns fall back to available fields.
- Duplicate content (same SHA-256) is skipped and reported; identical display names with different content coexist under separate document IDs.
- No delete of individual download history rows, no clear-library confirmation beyond document delete, no favorites UI despite `isFavorite` field.

## 6. Offline Viewer and Sharing Limitations

- PDF uses platform `PdfRenderer`: no text selection/search, annotations, page thumbnails, continuous scroll or fit modes; password-protected/encrypted/corrupt/empty PDFs show typed error with Share/Open-with fallback. Rendering runs on one dedicated thread with a 24 MiB byte-bounded bitmap cache; low-memory behavior is device-unverified.
- Images: still images only meaningfully (animated GIF/WebP show first frame), downsampled to max 2048 px, platform `ExifInterface` rotation, no color/EXIF metadata display. Owned bitmap recycling relies on Compose disposal ordering and is runtime-unverified.
- CSV/XLSX: read-only bounded tables (max 250 rows × 24 columns, 4096 chars/cell); XLSX previews only the first worksheet and does not evaluate formulas/styles/merged cells/charts. XML/ZIP parsing disables DOCTYPE/external entities and enforces caps, but is not exhaustively fuzzed.
- DOCX/ODT: visible text extraction only (max 200,000 chars, 4 MiB input); no layout/images/formatting fidelity; annotations/tracked changes/deleted text skipped. TXT supports UTF-8/BOM/UTF-16 with no encoding chooser.
- Legacy binary `.doc`/`.xls`, `.pptx`, `.rtf`, `.epub`, `.zip`, HTML/SVG and unknown types are unsupported for preview and fall back to details/Share/Open-with (if committed).
- Successful preview load (including unsupported-type Ready state) increments `open_count` and sets `last_opened_at`; missing/corrupt/error states do not.
- Viewer overlay state is in-memory/`rememberSaveable` document ID only; process-death page/zoom restoration and low-end performance are unverified.
- Sharing/Open-with uses generic Chooser intents with temporary grants; no package targeting/persistable grants. Runtime delivery to specific apps (WhatsApp/Gmail/Bluetooth/Drive), permission-denial paths and temporary grant lifetime are device-unverified. MIME fallback uses stored normalized MIME or extension.

## 7. Ads, Credits and Accessibility Limitations

- Native AdMob banner is test-ID-only in current builds, production disabled, no UMP consent, runtime ad fill/layout/lifecycle/suppression/failure behavior untested. The standard anchored adaptive API is deprecated in SDK 25.6.0 but retained deliberately for a small banner with deprecation suppression. One request per AdView, no retry/refresh; failure collapses space until recreated. Banner hidden while viewer is open or downloads are queued/downloading.
- Developer credits footer layout/font scaling/dark mode/email app launch/no-email-app Toast are runtime-unverified; website content is never modified.
- TalkBack/accessibility semantics for cards/PDF page jump/image description, dark-mode rendering and edge-to-edge/IME insets are static/unit-checked only, not device-verified.
- Settings tab is a placeholder with an independent-project disclaimer; no app preferences exist.

## 8. Security/Design Decisions and Deferred Items

- App-layer Android Keystore + AES-GCM encryption was assessed and **not adopted for v1** (rationale: app-private storage, backup/transfer disabled, no storage permissions, temporary `content://` grants, academic documents rather than credentials, platform FBE; app-level keys add loss/migration/streaming complexity without concrete threat reduction). Revisit if credentials/tokens, cloud backup/export or stronger threat model are introduced.
- Go/NDK/gomobile integration was assessed and **not adopted for v1** (Kotlin validation/parsers already implemented and unit-tested; Android components must stay Kotlin; no measured portable compute gap). Revisit only for a benchmarked portable workload.
- No cloud backup/sync; no Firebase; no analytics/crash reporting; no app-level privacy controls yet.
- Third-party cookies remain enabled for website compatibility and must not be changed without live verification.
- No notification/FGS code exists; no DataStore/preferences; no Hilt/Dagger.
- XML/ZIP parser and storage finalize edge cases are covered by unit/static tests, but adversarial/fuzz and low-memory device testing remain future work.
