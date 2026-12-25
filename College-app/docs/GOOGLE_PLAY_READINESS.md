# SOET Connect — Google Play Readiness Checklist (Batch 10)

**Status: NOT READY FOR PRODUCTION / PLAY SUBMISSION.**

As of Batch 10, the app builds and passes local JVM tests and lint, and debug/release artifacts exist, but multiple mandatory production blockers remain: unsigned release artifacts, no real AdMob production configuration, no written permission to monetize framed `soet.ac.in` content, no hosted privacy policy or in-app privacy-policy link, no UMP consent/privacy-options implementation, no Play declarations/listing assets, and no on-device runtime validation. Nothing in this document is Google/Play approval, compliance certification or legal advice. This checklist reflects known Play/AdMob requirements reviewed in Batch 8.5C and Batch 10; always re-check current official policies before submitting.

## 1. Current Artifact and Technical Baseline

| Item | Current state | Status |
|---|---|---|
| Package/application ID | `in.ac.soet.connect` | OK |
| App label | `SOET Connect` | OK (see branding/affiliation item) |
| Version | `versionName = "1.0.0"`, `versionCode = 1` | Bump `versionCode` for every Play upload |
| minSdk / targetSdk / compileSdk | 26 / 36 / 36.1 | Meets current target requirement as of build date; re-check Play target API policy at submission |
| App Bundle | `app/build/outputs/bundle/release/app-release.aab` (13,227,123 bytes) | **Built but UNSIGNED** — not uploadable until signed |
| Release APK | `app/build/outputs/apk/release/app-release-unsigned.apk` (13,839,947 bytes) | **Unsigned** — not installable/distributable |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` (18,582,214 bytes) | Debug-signed, debug/test only |
| Native libraries | None (pure Kotlin/Java + AndroidX/Play Services) | No separate ABI split/64-bit native issue |
| Permissions | App: `INTERNET`, `ACCESS_NETWORK_STATE`; merged Ads/WorkManager/AndroidX permissions (see `docs/BUILD_AND_RELEASE.md`) | No storage/location/camera/etc. app permissions; review Play Data safety/Advertising ID disclosures |
| Backup/cleartext | `allowBackup=false`, `fullBackupContent=false`, `usesCleartextTraffic=false`, data extraction rules exclude all | OK (Data safety still needs accurate disclosure) |
| Database | Room v3 with non-destructive migrations | OK |
| Tests | 115 JVM tests pass (17 suites), lint debug/release 0 errors/10 baseline warnings | JVM/static only; runtime validation still required |
| Release signing | No `signingConfigs`/keystore; artifacts unsigned | **BLOCKER** — create upload key/sign per `docs/BUILD_AND_RELEASE.md` |
| Runtime device verification | No device/emulator/test account; 15-step workflow not executed | **BLOCKER** — complete `docs/TESTING.md` workflow before distribution |
| Minification/R8 | `isMinifyEnabled = false` | Acceptable but not optimized; test if enabled |

## 2. Legal, Ownership and Branding Blockers

- [ ] **Written permission to display/frame and monetize third-party website content (RELEASE BLOCKER):** obtain explicit written permission from the owner/operator of `soet.ac.in` (college/university or authorized website owner) covering in-app display/framing of the site and ad monetization of the app shell. Record scope (app, site/content, ad format, duration). None is present/verified in this repo. Do not inject AdMob code into the WebView/website.
- [ ] **Institutional affiliation/branding:** do not claim official affiliation/endorsement/operation by SOET or Samrat Vikramaditya Vishwavidyalaya without written permission. Settings placeholder includes an independent-project disclaimer; store listing, screenshots and metadata must also be accurate and non-misleading. Confirm any necessary trademark/name/logo permissions for app icon/name/listing.
- [ ] **Third-party content/IP:** confirm rights to display any college logos/names/content and comply with website terms. External portals (MPOnline, Drive, social) have their own terms/privacy practices.
- [ ] **Developer Play Console account/verification:** ensure the Play Console account is active and complete any current developer identity/verification requirements and payments profile before submission.

## 3. Privacy, Consent and Data Safety Blockers

- [ ] **Hosted privacy policy:** publish an app-specific, publicly accessible HTTPS privacy policy (non-PDF, worldwide, no login required) covering all app processing: WebView browsing/cookies/session, local library/download history/import metadata, private document storage/no backup, support email and Share handoffs, Google Mobile Ads SDK data practices (IP address/general location, product interactions, diagnostics, device/account identifiers including advertising ID/app set ID, advertising/analytics/fraud prevention, encrypted in transit), and user control/deletion. Use `docs/PRIVACY_AND_SECURITY.md` as source material; it is not itself a hosted policy.
- [ ] **In-app privacy-policy link/screen (NOT IMPLEMENTED):** add a visible link/screen in the app (e.g., Settings placeholder) pointing to the hosted policy. Currently no privacy-policy screen/link exists.
- [ ] **UMP consent flow + privacy options (NOT IMPLEMENTED):** configure AdMob Privacy & messaging messages and implement UMP `requestConsentInfoUpdate`, `loadAndShowConsentFormIfRequired`, `canRequestAds`, and a privacy-options entry point for EEA/UK/Switzerland and applicable US-state opt-out/restricted data processing requirements; gate Mobile Ads SDK initialization and ad requests on consent (currently `AdMobInitializer`/banner do not implement consent gating). UMP 4.0.0 is only transitively present. Handle TFUA/child-directed/mixed-audience decisions if applicable.
- [ ] **Play Data safety form:** complete accurately including the third-party ads SDK's collection/sharing, encrypted-in-transit disclosure, data types (location estimate via IP, product interactions, diagnostics, device/other IDs/advertising ID/app set ID), WebView browsing/cookies/session data, library/download history/import metadata, support email/Share handoffs; confirm whether a data-deletion request mechanism is required for your app. Do not under-declare the AdMob SDK.
- [ ] **Ads declaration:** set Play App content → Ads = **Yes, my app contains ads** if any AdMob banner is retained; store listing shows "Contains ads". (Current builds show test ads only; production ads disabled.)
- [ ] **Advertising ID declaration:** review Play Console Advertising ID usage/declaration; the SDK manifest merge adds `AD_ID` and `ACCESS_ADSERVICES_*` permissions. Do not access ad ID directly or link it to persistent identifiers.
- [ ] **Content rating / target audience:** complete rating questionnaire and target-audience selection; verify Families policy implications if targeting children/mixed audience (do not assume college users are exempt from all rules).
- [ ] **Account creation/login:** app has no account system of its own; login is website-owned in WebView. Confirm Data safety treatment and ensure no credential/token collection by the app. Include any required account/data deletion information or justification if no app account exists.

## 4. Advertising / AdMob Blockers

- [ ] **Production ads stay disabled:** `PRODUCTION_ADS_ENABLED = false`; `PRODUCTION_APPLICATION_ID` and `PRODUCTION_BANNER_AD_UNIT_ID` are placeholders (`REPLACE_WITH_...`); invalid/placeholder production IDs fail closed. Current debug **and release** artifacts use Google official demo test IDs (`ca-app-pub-3940256099942544~3347511713` app ID in manifest and `ca-app-pub-3940256099942544/9214589741` banner). **Do not publish current release artifacts as a monetized production app.**
- [ ] **Real AdMob account/app/ad unit:** create/verify AdMob account (verification may take time), register `in.ac.soet.connect`, create a Banner ad unit, and record real App ID and banner unit ID from the AdMob console. Never invent values.
- [ ] **Production configuration:** replace `AdMobConfig.PRODUCTION_APPLICATION_ID` / `PRODUCTION_BANNER_AD_UNIT_ID` with real IDs, set `PRODUCTION_ADS_ENABLED = true`, and update the manifest `com.google.android.gms.ads.APPLICATION_ID` metadata to the same production App ID (tests check alignment). Rebuild, test with registered test devices only; **never click live ads and do not use live ads for testing**.
- [ ] **Privacy & messaging / app-ads.txt:** configure AdMob Privacy & messaging messages; publish `app-ads.txt` at the root of the developer website listed on the Play listing with the Google seller line (`google.com, pub-<publisher-id>, DIRECT`) and verify it in AdMob (if distributed on Play).
- [ ] **Placement/policy:** native anchored adaptive banner only in native app shell above credits/bottom navigation with non-clickable 8 dp separation; never in WebView/website content or document viewer; hidden during active downloads/viewer; one request per AdView, failure collapses; do not place near navigation/content click targets. Runtime test-ad fill/layout/lifecycle/suppression still unverified on device.
- [ ] **Regional consent:** production ads must not be enabled before applicable EEA/UK/Switzerland and US-state consent/privacy requirements are implemented and verified.

## 5. Signing, Release and Play Console Setup

- [ ] Create a real upload keystore (never commit it; see `docs/BUILD_AND_RELEASE.md` §4) and configure Gradle/manual signing; verify with `apksigner`/`jarsigner` that the release artifact is signed with the upload certificate (not Android Debug).
- [ ] Enroll in **Play App Signing** (upload key kept by developer; Google holds app signing key). Back up keystore/passwords securely; losing the upload key blocks updates unless upload-key reset is available.
- [ ] Bump `versionCode`/`versionName` (currently 1 / 1.0.0), build signed AAB (`:app:bundleRelease`) and verify signed release APK on real devices.
- [ ] Play Console app creation: package `in.ac.soet.connect`, default language, app name, app/developer contact email (`piyushmritunjay@gmail.com` or current support contact), category, pricing/free, countries/regions.
- [ ] Store listing assets (not present in repo): app icon, short/full description (accurate, no official affiliation claim), phone/tablet screenshots, feature graphic, privacy-policy URL, support contact. Do not misrepresent the app as an official college app or claim Google/college endorsement.
- [ ] App content declarations: Privacy policy, Ads, Data safety, content rating, target audience, Advertising ID, any required news/health/etc. declarations (verify current Play Console forms).
- [ ] Upload signed AAB to an **internal testing** track first; run Play Pre-launch report and real-device tests; fix issues before production rollout.
- [ ] Review current Play target API, developer verification, Data safety, Ads, Families and WebView/security policies at submission time; policies change.

## 6. Functional Quality and Runtime Validation

- [ ] Complete all 15 manual workflow steps in `docs/TESTING.md` on at least one real Android 8.0 device and one newer Android/WebView device/emulator: launch, open website, navigate approved/external links, login with website test account (email/password; check Google GIS fallback), download academic document, fee receipt if website exposes a link (external MPOnline otherwise), library entry, categorization, category change, history, SAF import, offline viewing, sharing, delete, network failure.
- [ ] Verify Room migrations on an existing app database if distributing updates; fresh install works with schema v3.
- [ ] Verify WebView SSL handling, cookie/session persistence across restart, no credential/token capture, Open in browser fallback, no storage permission prompt.
- [ ] Verify downloads: Drive/public PDFs, duplicate handling, retries, staging cleanup, error detail in History, process death/background behavior.
- [ ] Verify offline viewer formats (PDF pages/zoom/jump/corrupt; image decode/EXIF; CSV/XLSX limits; DOCX/ODT/TXT truncation; unsupported fallback) and FileProvider Sharesheet/Open-with delivery and denial/no-app paths.
- [ ] Verify accessibility/TalkBack semantics, dark mode, rotation, large fonts, edge-to-edge/IME insets.
- [ ] Verify AdMob official test ads only: SDK init, adaptive sizing/orientation, bottom-bar separation from credits/nav/content (8 dp), hidden in viewer and active downloads, lifecycle pause/resume/destroy, failure collapse/space release, request counts. Do not click live ads.
- [ ] Verify Settings placeholder disclaimer, developer credits layout/email launch/no-email-app Toast.
- [ ] Confirm no release-blocking lint errors; current lint 0 errors/10 baseline warnings; review/deprecation warnings (including deprecated anchored adaptive API in SDK 25.6.0) and decide whether to update when compileSdk 37 is adopted.

## 7. Known Deferred Features (Not Necessarily Play Blockers but Incomplete Scope)

- Settings UI/clear browsing data; per-download cancel/retry/clear-history actions; foreground-service progress notifications and notification-open viewer entry; file chooser upload; page-visit history; share-sheet import; Custom Tabs; blob download bridge; privacy-policy screen; UMP consent UI. See `docs/KNOWN_LIMITATIONS.md`.
- App-level Keystore/AES-GCM encryption and Go/NDK integration were explicitly assessed and not adopted for v1; document rationale if reviewers/users ask.

## 8. Minimum Go-Live Gate Summary

Do not submit/publish until **all** are true:

1. Written permission for displaying/framing and ad monetization of `soet.ac.in` content is obtained and retained.
2. Hosted HTTPS privacy policy is live and linked in-app + Play listing; Data safety/Ads/Advertising ID/target-audience/content-rating declarations completed.
3. UMP consent + privacy-options flow implemented/tested and ads init/requests consent-gated for applicable regions (or production ads remain disabled if launching ad-free; if ads enabled, real AdMob IDs/account/`app-ads.txt`/manifest alignment configured).
4. Release AAB signed with real upload key (Play App Signing configured), version incremented, build/lint/tests green.
5. 15-step device workflow and release-signed build verified on real devices; no critical defects.
6. Store listing assets/description accurate, no unpermitted institutional affiliation/endorsement claims, support contact configured.
