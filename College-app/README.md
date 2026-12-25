# SOET Connect

Independent Android app that displays the publicly accessible `https://soet.ac.in/` website in a native app shell and manages documents saved from it.

- Website: https://soet.ac.in/
- Package / application ID: `in.ac.soet.connect`
- Stack: Kotlin, Jetpack Compose, Material 3, Android WebView, Room, app-private storage, Google Mobile Ads (native banner only).
- **Affiliation notice:** SOET Connect is an independent project. It is **not officially affiliated with, endorsed by, or operated by** the School of Engineering & Technology (SOET), Samrat Vikramaditya Vishwavidyalaya, Ujjain, or the website operator unless explicit written permission has been obtained. Any official affiliation/endorsement claim requires written permission.

> Kotlin note: `in` is a hard keyword in Kotlin, so every Kotlin package/import for this app is written as `` `in`.ac.soet.connect... ``. The Android namespace/applicationId remain `in.ac.soet.connect`.

## Status — Batch 10 (Final Validation and Release Preparation) Complete

**Batch 10** ran clean debug/release builds, JVM tests, debug/release lint, APK/AAB inspection and signing checks, and wrote final documentation. **No device/emulator or authenticated test account was available, so the 15-step runtime workflow is not executed/verified.** Release signing, production ads, privacy policy/UMP consent and Play declarations remain production blockers (see below).

**Batch 9 — Security and Optimization** (completed) reviewed WebView/URL/SSL/cookie, download validation, private storage/FileProvider, Room integrity, permission, logging and lifecycle posture, and applied targeted hardening: explicit-only download error details in History, stricter storage finalization/cleanup, PDF/image bitmap release, off-main Library update/delete with typed failure handling, accessibility semantics and static security/logging regression tests. App-level Android Keystore/AES-GCM encryption and Go/NDK integration were assessed and intentionally not added for v1 (rationale in `docs/AI_HANDOFF.md` §8 and `docs/TECHNICAL_SPECIFICATION.md` §9).

**Implemented app behavior:**

- **Website:** the Website tab hosts the live `https://soet.ac.in/` site in a retained Android WebView using the website's own authentication and persistent cookie/session handling. Approved college/university/result/auth domains stay in the WebView; MPOnline, Google Drive/PDF links, WhatsApp/Maps/social links and unknown hosts open safely in the system browser; unsafe URL schemes and intent payloads are blocked. No native login, credential capture, auth bypass or SSL bypass exists.
- **Downloads:** document links download natively through WorkManager/OkHttp into app-private storage with progress feedback, HTTPS/header/size/validation checks, typed failures, duplicate handling and Room metadata.
- **Library:** lists downloaded and SAF-imported documents with automatic categorization (manual overrides persist), search, category filters, sorting, size/date/source metadata, preserved import provider/source metadata, rename and delete.
- **History:** shows download records with document name, date/time, source, file size, status and error details, handling deleted/missing library files gracefully.
- **Offline viewer:** Library cards, Library details and available History rows open a full-screen viewer: PDFs (platform `PdfRenderer` with page navigation, jump-to-page, zoom/pan), images (downsampled decode, EXIF rotation, zoom/pan), CSV/XLSX tables, and DOCX/ODT/TXT text, with a safe details/Share/Open-with fallback for unsupported or unreadable files.
- **Sharing:** Android Sharesheet/Open-with via a non-exported `FileProvider` limited to committed private documents, with temporary `content://` read grants and no storage permissions.
- **Developer credits:** permanent, non-editable native Compose footer (`Created by / Mritunjay Tiwari`, `Support / piyushmritunjay@gmail.com`, clickable email via `ACTION_SENDTO` with no-email-app feedback), never injected into WebView/website content.
- **Ads:** official Google Mobile Ads Android SDK (`com.google.android.gms:play-services-ads:25.6.0`) provides a small anchored adaptive native banner in the native bottom bar outside WebView, using Google's official test IDs in development; production IDs are placeholders and production ads remain disabled. The banner is placed above the credits footer with non-clickable 8 dp separation, reserves adaptive height while loading, collapses on failure, and is hidden on document viewing/sharing and while downloads are active.
- **Settings:** placeholder tab with the independent-project disclaimer; settings/clear browsing data are not implemented yet.

## Build, Test and Artifacts (verified 2026-12-25)

Requires JDK 17+ (JDK 21 used) and Android SDK platform `android-36.1` (path supplied in the git-ignored `local.properties`). Commands from `College-app/`:

```powershell
.\gradlew.bat clean :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:testDebugUnitTest :app:lintDebug :app:lintRelease --console=plain
```

Results:
- **BUILD SUCCESSFUL**.
- **JVM tests:** 115 tests, 0 failures, 0 errors, 0 skipped across 17 suites (`:app:testDebugUnitTest`; no `testReleaseUnitTest` task exists).
- **Lint debug/release:** 0 errors, 10 baseline warnings each (`GradleDependency` ×6, `NewerVersionAvailable` ×2, `ObsoleteSdkInt` ×1, `OldTargetApi` ×1).
- **Debug APK** (Android Debug certificate, APK Signature Scheme v2): `app/build/outputs/apk/debug/app-debug.apk` — 18,582,214 bytes.
- **Release APK** (unsigned): `app/build/outputs/apk/release/app-release-unsigned.apk` — 13,839,947 bytes.
- **Release AAB** (unsigned): `app/build/outputs/bundle/release/app-release.aab` — 13,227,123 bytes.
- Release artifacts are **unsigned** and not installable/publishable until signed using a real upload key; details and SHA-256 hashes are in `docs/BUILD_AND_RELEASE.md`. No signing credentials were invented or committed. `.gitignore` excludes `key.properties`, `*.jks` and `*.keystore`.

Install the debug APK for testing (debug-signed, test ad IDs, not a production build):

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

or transfer `app-debug.apk` to an Android 8.0+ device and open it. See `docs/INSTALLATION.md` for manual install, troubleshooting and release-artifact notes.

## Toolchain (resolved)

| Component | Version |
|---|---|
| Gradle wrapper | 9.9.4 (distribution SHA-256 pinned) |
| Android Gradle Plugin | 9.5.3 (built-in Kotlin) |
| Kotlin / Compose compiler plugin | 2.3.20 |
| KSP | 2.3.16 |
| Compose BOM | 2026.06.01 (Compose UI 1.11.4, Material 3 1.4.0) |
| activity-compose | 1.13.1 |
| navigation-compose | 2.9.8 |
| swipe-refresh-layout | 1.2.0 (added in Batch 3) |
| lifecycle | 2.10.0 |
| core-ktx | 1.18.0 |
| Room | 2.8.5 |
| WorkManager | 2.12.0 (added in Batch 5) |
| OkHttp | 5.4.0 (added in Batch 5; 5.5.1 requires compileSdk 37) |
| Google Mobile Ads SDK | 25.6.0 (`play-services-ads`, added in Batch 8.5B; transitive UMP 4.0.0, no Firebase) |
| JUnit | 4.13.2 |
| JDK / bytecode | JDK 21 / Java 17 target |
| compileSdk / targetSdk / minSdk | 36.1 (API 36 minor 1) / 36 / 26 |

The newest AndroidX releases on 2026-12-24 (Compose BOM 2026.12.00, core-ktx 1.20.0, navigation 2.10.2, lifecycle 2.11.x compose artifacts) require compileSdk 37/37.1 and were therefore pinned to the newest SDK 36.1-compatible versions. Kotlin is aligned with KSP 2.3.16's embedded Kotlin 2.3.20. No dependency, permission, Room schema or manifest declaration changed in Batch 9 or Batch 10; Room schema remains v3 (`app/schemas/in.ac.soet.connect.database.SoetDatabase/{1,2,3}.json`).

## AdMob configuration, privacy and policy

AdMob is used only for the native app-shell banner; it is never injected into the website/WebView content. Development/current builds use Google's official test app ID (`ca-app-pub-3940256099942544~3347511713`, also in `AndroidManifest.xml`) and anchored adaptive banner test unit ID (`ca-app-pub-3940256099942544/9214589741`) configured in `ads/AdMobConfig.kt`. **Do not use live ads for testing or click ads during development**; the demo unit IDs are not associated with an AdMob account and are safe for test traffic. Production ads are disabled (`PRODUCTION_ADS_ENABLED = false`); production IDs are placeholders (`REPLACE_WITH_ADMOB_APPLICATION_ID`, `REPLACE_WITH_ADMOB_BANNER_AD_UNIT_ID`) and invalid/placeholder production IDs fail closed. Nothing in this repo is approved by Google, and the notes below are engineering guidance, not legal advice or a compliance guarantee.

### Required before production (summary — full checklist in `docs/GOOGLE_PLAY_READINESS.md`)

- **Third-party website permission (release blocker):** obtain explicit written permission from the owner/operator of `soet.ac.in` covering in-app display/framing of the site and ad monetization before enabling production ads. Do not inject AdMob code into the WebView/website.
- **Privacy policy and in-app link:** publish an app-specific, publicly accessible HTTPS privacy policy (non-PDF, worldwide, no login) and link it in the Play Store listing **and inside the app**; disclose Google Mobile Ads SDK data practices (IP/general location, product interactions, diagnostics, device/account identifiers including advertising ID/app set ID), WebView cookies/browsing/session data, library/download-history/import metadata, and support-email/Share handoffs. No in-app privacy-policy link/screen exists yet.
- **Consent (where applicable):** for EEA/UK/Switzerland and US-state users, implement UMP consent/privacy-options flow (`requestConsentInfoUpdate`, `loadAndShowConsentFormIfRequired`, `canRequestAds`), gate SDK init/ad requests on consent, and handle TFUA/child-directed decisions. UMP 4.0.0 is only transitively present; **no consent UI is implemented yet**.
- **Google Play declarations:** set Ads = **Yes** if retaining ads, complete Data safety including AdMob SDK data, add privacy-policy URL, review Advertising ID/target audience/content rating/Families rules.
- **AdMob account/app setup:** create/verify AdMob account, register app `in.ac.soet.connect`, create a Banner ad unit, copy real IDs, configure Privacy & messaging, publish/verify developer-website `app-ads.txt`, and update manifest metadata to the real production App ID. Test only with test devices; never click live ads.
- **Release signing:** create a real upload key outside the repo, configure signing per `docs/BUILD_AND_RELEASE.md`, sign the AAB/APK, and use Play App Signing. Current release AAB/APK are unsigned.

## Documentation

- `docs/AI_HANDOFF.md` — persistent project memory (read first in a new session)
- `docs/ARCHITECTURE.md` — as-built architecture (Batch 10)
- `docs/BUILD_AND_RELEASE.md` — build commands, artifacts, release signing instructions (Batch 10)
- `docs/TESTING.md` — automated test breakdown, validation results, 15-step manual workflow and device setup (Batch 10)
- `docs/INSTALLATION.md` — install debug APK, permissions, first use, troubleshooting (Batch 10)
- `docs/PRIVACY_AND_SECURITY.md` — data processing, security controls, privacy/security limitations (Batch 10)
- `docs/KNOWN_LIMITATIONS.md` — known limitations, deferred features, production blockers (Batch 10)
- `docs/GOOGLE_PLAY_READINESS.md` — Play readiness checklist and go-live gate (Batch 10)
- `docs/TECHNICAL_SPECIFICATION.md` — consolidated technical specification (incl. §8 advertising/policy, §9 Batch 9 security review)
- `docs/phase-3-architecture.md` — pre-implementation architecture design baseline
- `docs/phase-4-project-plan.md` — milestones, dependency plan, risks
- `docs/batch-4-authentication-and-navigation.md` — approved domains, auth/session policy, external portal fallbacks, live checks
- `docs/batch-5-native-download-manager.md` — download pipeline, supported formats, security policy, tests, deferred items
- `docs/batch-1-analysis-and-plan.md`, `docs/phase-2-website-inspection.md` — initial analysis and live website inspection

## Runtime verification status

Batch 10 could not execute the app on a device/emulator (`adb devices` empty; no AVD/system image) and had no authenticated website test account. The 15-step workflow — launch, website, navigation, login, document download, fee receipt (conditional on website link; MPOnline is external), library entry, categorization, category change, history, phone import, offline opening, sharing, deletion and network failure — remains **not runtime-verified**. Live unauthenticated HTTPS checks on 2026-12-25 returned HTTP 200 for `https://soet.ac.in/`, `/login`, `/register/student` and `https://api.soet.ac.in/`. Use `docs/TESTING.md` to run the workflow on an Android 8.0+ device or emulator and record results before release.
