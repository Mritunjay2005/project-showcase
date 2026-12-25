# SOET Connect — Testing Instructions and Batch 10 Validation Record

> Batch 10 validation was performed as far as the environment allowed: clean build, JVM tests, debug/release lint, APK/AAB inspection, signing verification, and unauthenticated live HTTPS checks. **No connected device, emulator/AVD or authenticated test account was available**, so the 15-step runtime workflow was **not executed**. Nothing below should be read as a runtime test pass.

## 1. Automated JVM/Static Tests

From `College-app/`:

```powershell
.\gradlew.bat :app:testDebugUnitTest --console=plain
```

- HTML report: `app/build/reports/tests/testDebugUnitTest/index.html`
- XML results: `app/build/test-results/testDebugUnitTest/TEST-*.xml`
- Task existence: only debug unit tests are configured (`testReleaseUnitTest` is not a task).

### Batch 10 result (2026-12-25, clean build)

**115 tests, 0 failures, 0 errors, 0 skipped across 17 suites.**

| Test suite | Tests | Focus |
|---|---:|---|
| `website/LinkPolicyTest` | 16 | Approved-domain navigation, internal HTTP→HTTPS, external hosts, schemes/unsafe URLs, tel/mailto/sms intent validation, download routing |
| `downloads/DownloadValidationTest` | 13 | Filename/content-disposition validation, MIME/magic/ZIP validation, storage finalize/unsafe-name/overwrite cleanup guards, explicit download error detail |
| `downloads/DownloadResolverTest` | 12 | URL/Drive resolution, interstitial parsing, header/cookie/Referer policy |
| `viewer/OfficeDocumentsTest` | 9 | Synthetic XLSX/DOCX/ODT parsing, limits, hardened XML/DTD rejection |
| `documents/CategoryClassifierTest` | 8 | Category rules, import/download precedence, no invented fields |
| `viewer/ViewerFormatsTest` | 8 | Format/MIME classification, sharing MIME fallback, image sample size, text decoding/limits, CSV parsing/limits |
| `viewer/DocumentPreviewLoaderTest` | 7 | Offline text/unsupported loads, mark-opened, missing/mismatch/corrupt/unknown/staging rejection |
| `documents/ImportManagerTest` | 6 | SAF metadata capture, SHA duplicate skip, duplicate display names, failure/staging cleanup, DB-failure cleanup, mixed results |
| `documents/LibraryQueryTest` | 6 | Search, category filter, sorting, formatting |
| `ads/AdMobIntegrationTest` | 5 | Official test IDs, disabled production placeholders/fail-closed selection, visibility policy, manifest/Gradle/Application wiring, native layout/lifecycle/absence from WebView/viewer source |
| `documents/DocumentRepositoryTest` | 5 | Rename/category persistence, validation, delete row + files, flow mapping, SHA lookup |
| `downloads/DownloadHistoryTest` | 5 | History mapping, deleted/missing/size-mismatch states, error detail, formatting |
| `security/SecurityConfigurationTest` | 5 | Manifest permissions/storage flags, exported components/FileProvider, data-extraction rules, WebView hardening/no SSL bypass/bridge, no logging/println/printStackTrace in main sources |
| `sharing/ShareFilePolicyTest` | 3 | Committed-file-only policy, staging/hidden/outside/traversal rejection, ID/file-name match |
| `ui/DeveloperCreditsTest` | 3 | Fixed identity/mailto URI, footer wiring/absence from website sources, manifest query assertions |
| `navigation/AppDestinationTest` | 2 | Navigation destination model |
| `sharing/SharingConfigurationTest` | 2 | Non-exported read-grant FileProvider manifest, no storage permissions, `file_paths.xml` only committed documents |
| **Total** | **115** | **17 suites** |

### What the JVM suite does not cover

The tests are plain JUnit JVM/static tests with fakes for repositories/storage; there is no `src/androidTest` instrumentation/UI test source set and no Robolectric. They do not exercise Android framework WebView, cookie/session behavior, SAF picker, Room on-device migrations, WorkManager, `PdfRenderer`, `BitmapFactory`/EXIF, Compose rendering, FileProvider delivery, intents/choosers or live AdMob serving. Those remain manual/device validation items.

## 2. Build, Lint and Artifact Verification

```powershell
.\gradlew.bat clean :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:testDebugUnitTest :app:lintDebug :app:lintRelease --console=plain
```

Batch 10 result: **BUILD SUCCESSFUL**.
- `lintDebug`: 0 errors, 10 warnings (`GradleDependency` ×6, `NewerVersionAvailable` ×2, `ObsoleteSdkInt` ×1, `OldTargetApi` ×1).
- `lintRelease`: 0 errors, 10 warnings (same baseline).
- Debug APK: **signed** with Android Debug certificate, APK Signature Scheme v2; 18,582,214 bytes.
- Release APK `app-release-unsigned.apk`: **unsigned** (`apksigner verify`: DOES NOT VERIFY / missing `META-INF/MANIFEST.MF`), 13,839,947 bytes.
- Release AAB `app-release.aab`: **unsigned** (`jarsigner -verify`: no manifest / jar is unsigned), 13,227,123 bytes.
- Manifest/APK inspection with `aapt2` (build-tools 37.0.0): package `in.ac.soet.connect`, version 1/1.0.0, minSdk 26, targetSdk 36, compileSdk 36, label `SOET Connect`, launchable `MainActivity`; app permissions `INTERNET` + `ACCESS_NETWORK_STATE`; no storage permissions; merged Ads/WorkManager/AndroidX permissions as listed in `docs/BUILD_AND_RELEASE.md`; `allowBackup=false`, `usesCleartextTraffic=false`, `dataExtractionRules` present, `MainActivity` exported, `FileProvider` non-exported with `grantUriPermissions=true`.
- Room schema v3 unchanged; no dependency, permission, manifest declaration or schema changes in Batch 10.

Useful inspection commands (adjust SDK path):

```powershell
$bt = "C:\Users\<user>\AppData\Local\Android\Sdk\build-tools\37.0.0"
& "$bt\aapt2.exe" dump badging app\build\outputs\apk\debug\app-debug.apk
& "$bt\aapt2.exe" dump permissions app\build\outputs\apk\debug\app-debug.apk
& "$bt\aapt2.exe" dump xmltree app\build\outputs\apk\release\app-release-unsigned.apk --file AndroidManifest.xml
& "$bt\apksigner.bat" verify --verbose --print-certs app\build\outputs\apk\debug\app-debug.apk
& "$bt\apksigner.bat" verify --verbose --print-certs app\build\outputs\apk\release\app-release-unsigned.apk
jarsigner -verify -verbose -certs app\build\outputs\bundle\release\app-release.aab
```

## 3. Live Unauthenticated Checks (Batch 10)

- `curl.exe` checks on 2026-12-25: `https://soet.ac.in/` → HTTP 200 with valid TLS (`ssl_verify_result=0`), `https://soet.ac.in/login` → 200, `https://soet.ac.in/register/student` → 200, `https://api.soet.ac.in/` → 200.
- No website login, registration, credential submission, portal access or authenticated download was performed.
- The website's home shell did not expose static fee/receipt text in the HTML fetched (SPA); documented fee/enrolment links route to external MPOnline. The app has no native payment/receipt flow; receipt support depends on whether the website exposes a downloadable document link. This remains unverified.

## 4. 15-Step Manual Validation Workflow

**Environment status before validation:** `adb devices -l` returned an empty device list; no emulator AVD/system image was present; no website test account was available. Therefore all runtime steps below are **NOT EXECUTED / BLOCKED** and must be performed on a real device or emulator (API 26+) with a test account before release.

| # | Step | Expected behavior / acceptance | Batch 10 status and available evidence |
|---:|---|---|---|
| 1 | Launch app | App starts to native shell (Website tab) with bottom tabs Website/Library/History/Settings, developer credits footer, policy-gated banner; no crash | **Not runtime executed (no device/emulator).** Static/build checks: launcher `MainActivity` exported, APK installable (debug-signed), manifest valid. |
| 2 | Open college website | Website tab loads live `https://soet.ac.in/` in retained WebView with progress/error/retry/pull-to-refresh; no native login | **Not runtime executed.** Live HTTPS reachability returned 200; WebView settings/SSL cancel/no bridge covered by `SecurityConfigurationTest` and source review. |
| 3 | Navigate pages | Approved college/university/result/auth pages stay in WebView (with internal HTTP→HTTPS upgrade); MPOnline/Drive/social/unknown external HTTPS open in system browser; unsafe schemes/intents blocked | **Not runtime executed.** `LinkPolicyTest` (16) and `LinkPolicy` review cover routing matrix; actual WebView/browser hand-off untested. |
| 4 | Log in using existing website authentication | Website login inside WebView works with test account; session/cookies persist across tabs/rotation and restart per website cookie lifetime; app never captures credentials/tokens | **Not runtime executed (no test account).** Static design: no credential/cookie/JWT access, cookie flush points present. Google GIS in WebView may be blocked (`disallowed_useragent`); use email/password or Open in browser if needed. |
| 5 | Download academic document | Tapping a supported document/Drive link queues a native WorkManager download; banner/toast progress; file stored privately; no storage permission prompt; validation/errors behave | **Not runtime executed.** Unit tests cover resolver/validation/storage/error detail; WorkManager/OkHttp/WebView wiring static-verified. |
| 6 | Download fee receipt if website supports it | If the website exposes a downloadable fee-receipt link, the app downloads it like any supported document and files it under Fee Receipts; otherwise fee/enrolment links open external MPOnline and no native receipt exists | **Not runtime executed; support not confirmed.** Website's fee/enrolment flow is external MPOnline (`vikram.mponline.gov.in`); app has no native MPOnline payment/receipt flow. Treat receipt download as conditional on a website-provided document link. |
| 7 | Verify library entry | Downloaded document appears in Library with name, size, date, source, category badge; details dialog shows metadata; survives app restart | **Not runtime executed.** Repository/query tests and Room flow wiring verified statically/unit. |
| 8 | Verify categorization | Automatic category (e.g., syllabus/results/fee receipt/notice/timetable/assignment/academic/other) matches metadata rules; no invented semester/year/subject | **Not runtime executed.** `CategoryClassifierTest` (8) covers rules. |
| 9 | Change category | Manual category change in Library details persists, updates filter chips/counts, and is not overwritten by reclassification | **Not runtime executed.** Repository tests cover update persistence; UI dialog Compose interaction untested. |
| 10 | Check download history | History tab lists download record with name, date/time, source, size, status; completed file shows available; error detail shown for failures; deleted/missing library file handled gracefully | **Not runtime executed.** `DownloadHistoryTest` (5) covers mapping/states/error detail. |
| 11 | Import phone document | Import button opens SAF multi-pick with no storage permission; selected file copies/validates/dedupes and appears as Imported from phone/Downloads/provider with provenance; unsupported/duplicate/failure reported | **Not runtime executed.** `ImportManagerTest` (6) covers metadata/dedupe/cleanup with fakes; SAF picker/metadata provider behavior device-untested. |
| 12 | Open document offline | With network off, tapping Library card (or History completed+available row) opens full-screen viewer; PDF/image/CSV/XLSX/DOCX/ODT/TXT render within bounds; unsupported/corrupt/missing show safe fallback with details/Share/Open-with; last-opened updates | **Not runtime executed.** Parser/loader/format tests (32 tests across viewer suites) cover logic; `PdfRenderer`/`BitmapFactory`/EXIF/Compose rendering untested on device. |
| 13 | Share document | Details/Share or Open-with launches Android Sharesheet/chooser with a temporary `content://` URI; receiver can open the file; no private path/`file://`; missing/no-app errors handled | **Not runtime executed.** `ShareFilePolicyTest`/`SharingConfigurationTest` cover committed-file policy and non-exported FileProvider config; actual Sharesheet delivery/permission grants device-untested. |
| 14 | Delete document | Delete confirmation removes library row and private file; History snapshot remains gracefully (deleted state); storage usage/listing update | **Not runtime executed.** `DocumentRepositoryTest` covers row+file deletion with fake storage; actual file cleanup/UI untested. |
| 15 | Test network failure | With airplane mode/offline: Website shows native offline/error state with Retry; download fails/retries per policy and History shows error; offline library/viewer still open stored documents; no crash | **Not runtime executed.** Resolver/error tests cover parts; actual WebView offline UI, WorkManager retry/constraint/process-death and FileProvider offline behavior device-untested. |

## 5. How to Execute the Manual Workflow on a Device

1. Install the **debug** APK (see `docs/INSTALLATION.md`):
   ```powershell
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   ```
2. Use a physical Android 8.0+ device or create an emulator API 26+; enable USB debugging for `adb`; keep network available for steps 1–11.
3. Prepare a test account with the website owner/administrator (never commit credentials) and a small test PDF and an allowed import file on the device/Downloads folder.
4. Run steps 1–14 with network, observing logs/behavior; for step 5 use a real public syllabus/document link and confirm storage/category/history. For step 6 check only links the website actually exposes; do not attempt payments or use external MPOnline credentials unless authorized.
5. For step 12, turn on airplane mode after downloading/importing and confirm the private files open offline. For step 15, turn airplane mode on before launching/refreshing Website and tapping a new download; verify error/retry state and that existing offline library files still open.
6. Record device model, Android/WebView version, test account/source, each step result, screenshots/logs as needed, and any defects found. Also test:
   - Room migration on an existing install (v1/v2 → v3) if possible.
   - Share to at least one external app and cancel/deny paths; check no storage permission prompt.
   - TalkBack/accessibility and dark mode; small/large font/rotation.
   - AdMob official test ads only: verify banner placement above credits and bottom nav, hidden in viewer/downloads, lifecycle, failure collapse; **never click live ads**. Since production ads are disabled, only Google demo ads are expected.
   - Release signed build installation and upgrade from debug (signature mismatch requires uninstall/fresh install).
7. Do not mark any step passed without executing it. Do not publish current release artifacts until signing + Play readiness blockers are complete.

## 6. Adding/Changing Tests

- Place JVM tests under `app/src/test/java/in/ac/soet/connect/...` using JUnit 4 (`org.junit.Test`, `org.junit.Assert.*`).
- Use existing fakes/patterns in `DocumentRepositoryTest`, `ImportManagerTest`, `DocumentPreviewLoaderTest`; pure logic should stay free of Android imports where practical.
- Run `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:lintRelease --console=plain` after changes and report exact counts; never claim tests that were not run.
