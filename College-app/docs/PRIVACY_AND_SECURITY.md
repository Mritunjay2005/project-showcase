# SOET Connect — Privacy and Security Explanation

> **Independent project notice:** SOET Connect is an independent Android app that displays the publicly accessible `https://soet.ac.in/` website in a WebView. It is not officially affiliated with, endorsed by, or operated by the School of Engineering & Technology (SOET), Samrat Vikramaditya Vishwavidyalaya, Ujjain, or the website operator unless explicit written permission has been obtained. This document is an engineering explanation of the app's actual behavior as built in Batch 10; it is **not a published privacy policy, not legal advice, and not a claim of Google Play approval or regulatory compliance.**

## 1. Purpose and Scope

SOET Connect lets a user view the live college website using the website's own authentication and save/import documents for offline use. The app has **no separate account system, no backend server, no Firebase, no cloud synchronization and no analytics/crash-reporting SDK**. Document bytes and metadata stay on the device in app-private storage. The only third-party SDK in the app is the Google Mobile Ads SDK used for a native banner in the app shell; see §4.

Before publishing on Google Play, the developer must publish an app-specific privacy policy at a public HTTPS URL, link it in the Play listing **and inside the app**, and complete the Play Data safety and Ads declarations. As of Batch 10 there is **no in-app privacy-policy screen/link and no UMP consent flow**; production ads remain disabled. See `docs/GOOGLE_PLAY_READINESS.md`.

## 2. Data the App Processes

### 2.1 Website browsing and authentication

- The Website tab loads the live `https://soet.ac.in/` site in a retained Android WebView. Approved college/university/result/auth pages stay in the WebView; external hosts open in the system browser or approved system intents (`tel:`, `mailto:`, `sms:`).
- Website login, registration, sessions and any third-party sign-in are handled entirely by the website. The app does **not** capture, store, read, log or inject credentials, cookies-as-auth-logic, JWTs or localStorage tokens. It does not store a "logged in" flag.
- The WebView has JavaScript, DOM storage and legacy database enabled because the live site requires them. Cookies/local storage are stored in the Android WebView cookie/data stores and session data is owned by the website. Third-party cookies are intentionally enabled for site authentication/embedded content. Cookies are flushed on main-frame page finish, on `onStop`, before destroying a crashed WebView, and when the ViewModel is cleared.
- The website's own privacy practices govern data submitted to the website (forms, login, applications, payments, etc.). External portals such as MPOnline (`vikram.mponline.gov.in`, `dte.mponline.gov.in`) open in the system browser and have separate privacy practices.
- There is currently no "Clear browsing data" UI; clearing app data via Android Settings removes WebView storage, or the website's logout/clear-cookie behavior applies.

### 2.2 Downloads

- When the user starts a download from the website, the app resolves the document URL (including supported Google Drive links), downloads it over HTTPS with WorkManager/OkHttp, validates it and stores it in app-private storage.
- Download requests use a separate OkHttp client with **no cookie jar and no `Authorization` header**. WebView cookies and a `Referer` header are attached only for approved site hosts over HTTPS and are stripped when the request crosses to another host or leaves HTTPS.
- Persisted download metadata includes the document title/file name, MIME type, size, category, source/page URL and title, timestamps/status, error detail (truncated to 300 characters, explicit only) and the private file path/ID. Download history keeps a snapshot after a library document is deleted (`document_id` becomes `NULL`).
- A failed/cancelled download cleans its staging file; workspace caps are 250 MiB per file and a 50 MiB free-space reserve.

### 2.3 Library, categories, history and imports

- The native Library stores document rows (title, file name, MIME, size, category, origin DOWNLOAD/IMPORT, source metadata, timestamps, last-opened count/time) in a local Room v3 database. Automatic categorization uses file name/MIME and (for downloads only) source URL/page/title metadata; it does not inspect document content or invent semester/year/subject fields. Manual category changes persist.
- When the user imports a document with the system SAF picker, the app reads only the selected document(s), copies them in chunks into app-private staging, validates them, hashes them with SHA-256, deduplicates identical content, and stores the copy in app-private `filesDir/documents`. Import provenance (display name, size if provided, MIME, last-modified if provided, provider label/authority, source URI) is stored as metadata. The app requests **no storage permission** and keeps **no persistable URI permission**; the source URI is provenance only.
- Download history stores record snapshots (document name, source, timestamps, status, error detail, size) locally. Missing/deleted/mismatched private files are checked locally.

### 2.4 Offline viewing and sharing

- Opening a document reads the committed app-private file locally. PDFs use platform `PdfRenderer`; images use `BitmapFactory` with downsampling and EXIF rotation; CSV/XLSX/DOCX/ODT/TXT are parsed locally with bounded limits and hardened XML/ZIP handling. No document content is sent to a server by the app.
- Sharing/Open-with uses Android's Sharesheet/chooser with a non-exported `FileProvider` and temporary `content://` read grants for the selected committed file. Only the file URI/title/MIME leave the app; no private filesystem paths or `file://` URIs are exposed. The receiving app (e.g., Gmail, WhatsApp, Drive, Bluetooth) handles its copy according to its own privacy practices and may retain it. No persistable grant is requested.

### 2.5 Developer credits and support email

- The native credits footer shows the fixed developer name and support email `piyushmritunjay@gmail.com`; it is not injected into website content. Tapping the email launches the user's email app with an `ACTION_SENDTO mailto:` intent. The app does not send email automatically; whatever the user sends is handled by their email provider and received by the developer. No email permission or contact access is requested.

### 2.6 Advertising (Google Mobile Ads SDK)

- The app includes the official Google Mobile Ads Android SDK `com.google.android.gms:play-services-ads:25.6.0` for a small anchored adaptive native banner in the app shell outside the WebView. It is never injected into website/WebView content and is hidden in the document viewer and while downloads are active.
- **Current release status:** both debug and release artifacts are configured with Google's official **demo/test** app and banner IDs (`ca-app-pub-3940256099942544~3347511713`, `ca-app-pub-3940256099942544/9214589741`). Production IDs are placeholders and `PRODUCTION_ADS_ENABLED = false`. The app does not access the advertising ID directly or link it to other identifiers. The SDK may still initialize/request test ads in current builds, so its data practices are relevant to any distributed build.
- Google's Mobile Ads SDK may collect/process data such as IP address (which may be used to estimate general location), user product interactions, diagnostics, and device/account identifiers (advertising ID, app set ID, other identifiers where applicable) for advertising, analytics and fraud prevention, encrypted in transit. The SDK manifest merge adds `com.google.android.gms.permission.AD_ID` and `android.permission.ACCESS_ADSERVICES_AD_ID` / `_ATTRIBUTION` / `_TOPICS`; these are library-merged permissions, not app-written permissions. See Google's Play data disclosure: `https://developers.google.com/admob/android/privacy/play-data-disclosure`.
- **Production blockers:** production ads must not be enabled until (a) explicit written permission from the website/college owner covers displaying/framing `soet.ac.in` and monetizing with ads, (b) a hosted privacy policy exists and is linked in the app and Play listing, (c) the UMP consent flow and privacy-options entry point are implemented and tested for applicable regions, (d) real AdMob IDs/account/app unit/`app-ads.txt` are set up, and (e) Play Ads/Data safety/target-audience declarations are completed. Google's EU User Consent Policy and US state privacy requirements may apply. No live ads may be clicked during testing.

## 3. Storage, Permissions, Retention and Deletion

- **Private storage:** committed documents live at app-private `filesDir/documents/<documentId>/<fileName>`; staging at `filesDir/documents/.staging/<recordId>.part` is excluded from library resolution/usage and cleaned up on failure/startup reconciliation. `DocumentStore` enforces canonical path containment, identifier/filename validation and cleanup on failed finalization.
- **No backup/device transfer:** `allowBackup=false`, `fullBackupContent=false`, `usesCleartextTraffic=false`, and `data_extraction_rules.xml` excludes root/file/database/sharedpref/external from cloud backup and device transfer. Uninstalling the app or clearing app data removes local documents, database/history and WebView data.
- **No app-level encryption:** v1 relies on Android file-based encryption and app-private storage, not an Android Keystore/AES-GCM layer. Documents are academic files rather than credentials/tokens; backup/device transfer are disabled and sharing is grant-based. This was an explicit Batch 9 decision; revisit if credentials/tokens, cloud backup/export, or a stronger threat model are added.
- **Permissions:** app-declared permissions are only `INTERNET` and `ACCESS_NETWORK_STATE`; no storage, location, camera, microphone, contacts or account permissions. Merged SDK permissions currently also include the AdMob/Advertising Services permissions above, WorkManager's `WAKE_LOCK` and `FOREGROUND_SERVICE`, and AndroidX's app-scoped `in.ac.soet.connect.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. The `<queries>` entries expose only safe https/tel/mailto/sms handler discovery.
- **Deletion:** deleting a library document removes its Room row and best-effort removes its private `documents/<id>/` directory; its download history snapshot may remain with no document link. There is currently no clear-history UI; clearing app data/uninstalling removes everything. Copies already handed to other apps are outside the app's control.

## 4. Security Controls Implemented

- **WebView:** file/content access, file-URL cross-access, mixed content, multiple windows and release WebView debugging are off; Safe Browsing is on; media requires a user gesture; JavaScript bridge, request interception, DOM/URL injection and script injection are absent. SSL errors always call `handler.cancel()`; there is no certificate bypass.
- **Link policy:** `LinkPolicy` uses an explicit exact-host registry, validates URL length/control characters/host/port/userinfo, upgrades internal HTTP site hosts to HTTPS, restricts subframes to HTTPS, blocks unsafe schemes and unsafe `tel:`/`mailto:`/`sms:` payloads, and sends external hosts to the system browser. Raw web-content intents/extras are not accepted.
- **Downloads:** HTTPS-only interceptor; host-scoped cookies/Referer; no cookie jar/Authorization; bounded streaming, size/free-space caps, SHA-256, MIME/magic/ZIP/filename validation, duplicate handling, bounded retries and typed errors.
- **Private storage and sharing:** canonical containment, safe single-component filenames, refusal to overwrite/reuse an existing document directory, cleanup on failure, non-exported `FileProvider` exposing only `files-path/documents/`, strict `ShareFilePolicy` requiring a committed canonical `documents/<id>/<fileName>` match, and temporary `content://` grants only.
- **Database and lifecycle:** Room v3 with explicit non-destructive `MIGRATION_1_2`/`MIGRATION_2_3`, guarded download status transitions, transactional completion, off-main library mutations with failure mapping, WebView lifecycle/cookie flush/destroy handling and startup staging reconciliation.
- **Logging:** main Kotlin sources contain no `android.util.Log`, `println`, `printStackTrace`, `System.out` or `System.err`; static JVM tests enforce this and the manifest/WebView hardening flags.
- **Dependencies/architecture decisions:** no Firebase/cloud/analytics SDK; no Go/NDK/gomobile in v1 (validation/parsers are Kotlin and unit-tested); no app-level Keystore/AES-GCM layer in v1.

## 5. Known Security/Privacy Limitations and Unverified Items

- No runtime verification on a real device/emulator with an authenticated test account was possible in Batch 10 (no device, no AVD, no test account). WebView/auth/session behavior, downloads, SAF import, offline rendering, FileProvider sharing, accessibility and AdMob test-ad behavior remain device-unverified. See `docs/KNOWN_LIMITATIONS.md` and `docs/TESTING.md`.
- No hosted privacy policy exists yet and no in-app privacy-policy link/screen or UMP consent/privacy-options UI is implemented. No Play Ads/Data safety declarations have been submitted. Production ads are disabled.
- Third-party cookies remain enabled in the WebView by design for site compatibility; disabling them would require live verification. The website/external portals can change independently and are outside app control.
- Debug builds are signed with the Android debug key and include WebView debug enablement for debuggable builds; debug/release artifacts are not production-signed. Release APK/AAB are unsigned.
- `SettingsScreen` is currently a placeholder with an independent-project disclaimer; no user-facing privacy controls exist there yet.
- XML/ZIP/document parser hardening has bounded tests but is not exhaustively fuzzed; runtime low-memory bitmap behavior and PDF/image handling are untested on a device.
- Nothing in this repository is approved by Google or Play, and this document does not replace legal advice or a published privacy policy.

## 6. Related Documents

- `docs/GOOGLE_PLAY_READINESS.md` — Play readiness checklist and blockers
- `docs/KNOWN_LIMITATIONS.md` — known limitations and deferred features
- `docs/ARCHITECTURE.md` — as-built architecture
- `docs/BUILD_AND_RELEASE.md` — build/signing instructions
- `docs/TESTING.md` — automated and manual validation status
- `docs/INSTALLATION.md` — install instructions and permissions
