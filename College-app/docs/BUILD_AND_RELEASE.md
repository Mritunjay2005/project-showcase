# SOET Connect — Build and Release Instructions (Batch 10)

Commands below are for Windows PowerShell from the `College-app/` project root.

## 1. Prerequisites

- **JDK 17 or newer** (JDK 21 was used; bytecode target is Java 17).
- **Android SDK** with `platforms;android-36.1` (compileSdk 36.1) and suitable build-tools (36.1.0/37.0.0 were present). The SDK path is supplied in the git-ignored `local.properties` file (for example `sdk.dir=C\:\\Users\\<user>\\AppData\\Local\\Android\\Sdk`).
- No `cmdline-tools`/`sdkmanager` is required by the build; no additional SDK components were installed in Batch 10.
- Pinned Gradle wrapper **9.9.4** is committed; the wrapper distribution SHA-256 is pinned.
- A connected Android 8.0+ (API 26+) device or emulator is only needed for installation/manual testing, not for compiling/testing JVM code or lint.

Gradle wrapper, AGP 9.5.3, Kotlin 2.3.20, KSP 2.3.16, Compose BOM 2026.06.01, Room 2.8.5, WorkManager 2.12.0, OkHttp 5.4.0 and Google Mobile Ads 25.6.0 are pinned in `gradle/libs.versions.toml` / `gradle/wrapper/gradle-wrapper.properties`. Do not change compileSdk/dependency pins without approval; newer AndroidX artifacts require compileSdk 37.x and OkHttp 5.5.1 was rejected by AAR metadata (compileSdk 37).

## 2. Build, Test and Lint Commands

```powershell
# Debug APK
.\gradlew.bat :app:assembleDebug --console=plain

# JVM unit/static tests (debug variant)
.\gradlew.bat :app:testDebugUnitTest --console=plain

# Lint (debug and release)
.\gradlew.bat :app:lintDebug :app:lintRelease --console=plain

# Release APK and Android App Bundle
.\gradlew.bat :app:assembleRelease :app:bundleRelease --console=plain

# Full Batch 10 clean verification command
.\gradlew.bat clean :app:assembleDebug :app:assembleRelease :app:bundleRelease :app:testDebugUnitTest :app:lintDebug :app:lintRelease --console=plain
```

Notes:
- There is no `:app:testReleaseUnitTest` task; JVM tests run only for debug (`testDebugUnitTest`).
- Build outputs are under `app/build/outputs/`. Reports: tests at `app/build/reports/tests/testDebugUnitTest/index.html`, lint at `app/build/reports/lint-results-debug.html` and `app/build/reports/lint-results-release.html`, SARIF alongside.

## 3. Batch 10 Build Artifacts and Exact Results

The clean verification command above completed **BUILD SUCCESSFUL** on 2026-12-25.

| Artifact | Path (relative to `College-app/`) | Size (bytes) | SHA-256 | Signed? |
|---|---|---:|---|---|
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` | 18,582,214 | `F9D1F3628601B89AFC284B5D3F82EFFAFC949815E1154AC92EF04445A0C6D9F3` | Yes, Android Debug key (APK Signature Scheme v2) — development/testing only |
| Release APK | `app/build/outputs/apk/release/app-release-unsigned.apk` | 13,839,947 | `AB7AFA8792043A045768D6235BBB513EA9926835C1B70DA7E79C5853B4220FDD` | **No — unsigned** |
| Release AAB | `app/build/outputs/bundle/release/app-release.aab` | 13,227,123 | `BA2BD4CE8459E193693C3295AC614D8DF3FAB5F7C23AA7EDA79469811EC470AF` | **No — unsigned** (`jarsigner -verify`: "jar is unsigned") |

Verification results:
- JVM tests: **115 tests, 0 failures, 0 errors, 0 skipped across 17 suites** (`testDebugUnitTest`).
- Lint debug and release: **0 errors, 10 warnings each** (baseline: `GradleDependency` ×6, `NewerVersionAvailable` ×2, `ObsoleteSdkInt` ×1, `OldTargetApi` ×1).
- `apksigner verify --verbose` confirms the debug APK verifies with the Android Debug certificate; the release APK **does not verify** (missing signature).
- `aapt2 dump badging` for debug/release: package `in.ac.soet.connect`, versionCode `1`, versionName `1.0.0`, minSdk `26`, targetSdk `36`, compileSdk `36`, label `SOET Connect`, launchable activity `in.ac.soet.connect.MainActivity`.
- `aapt2 dump permissions` for debug/release: app `INTERNET`, `ACCESS_NETWORK_STATE`; merged library permissions `com.google.android.gms.permission.AD_ID`, `ACCESS_ADSERVICES_AD_ID`, `ACCESS_ADSERVICES_ATTRIBUTION`, `ACCESS_ADSERVICES_TOPICS`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, and app-scoped `in.ac.soet.connect.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; no storage permissions.
- Release manifest inspection: `allowBackup=false`, `usesCleartextTraffic=false`, `dataExtractionRules` present, launcher `MainActivity` exported, `FileProvider` non-exported with `grantUriPermissions=true`.
- Room schema remains v3 (`app/schemas/in.ac.soet.connect.database.SoetDatabase/{1,2,3}.json`); no dependency, permission, schema or manifest declaration changes in Batch 10 (only the Settings placeholder string and `proguard-rules.pro` comment were edited in app sources).
- **Runtime/install verification was not performed:** no connected device, emulator/AVD or website test account was available. Release APK/AAB are unsigned and must not be treated as installable/publishable. See `docs/TESTING.md`.

## 4. Release Signing — Do Not Invent Credentials

**Never commit keystores, passwords or `key.properties` to this repository.** The repository currently has no signing configuration (`signingConfigs` is absent; `release` has `isMinifyEnabled = false` and only ProGuard files) and Batch 10 intentionally did not create or invent signing credentials. The release artifacts above are unsigned; the debug APK uses the standard Android Debug certificate and is not suitable for production/Play.

### 4.1 Generate an upload keystore (developer machine, outside the repo)

Choose strong random passwords and store the keystore + passwords securely (password manager/secure backup). Losing the upload key may prevent updates unless Play App Signing upload-key reset is available.

```powershell
keytool -genkeypair -v -keystore "$env:USERPROFILE\soet-connect-upload.jks" -alias soet-connect-upload -keyalg RSA -keysize 2048 -validity 10000
```

Use your real identity/organization details and passwords when prompted; do not reuse example values. Keep the keystore file outside the Git working tree (the path above is outside `College-app/`), or otherwise ensure it is git-ignored and backed up securely.

### 4.2 Option A — Gradle signing configuration (recommended)

Create a git-ignored `key.properties` in `College-app/` (the `.gitignore` now ignores `key.properties`, `*.jks` and `*.keystore`):

```properties
storeFile=C:/Users/<your-user>/soet-connect-upload.jks
storePassword=<your-store-password>
keyAlias=soet-connect-upload
keyPassword=<your-key-password>
```

Then, in `app/build.gradle.kts` (this is a documented example — it has **not** been applied so that unsigned builds keep working without secrets), load the properties and add a release signing config:

```kotlin
import java.io.FileInputStream
import java.util.Properties

val keystoreProperties = Properties()
val keystorePropertiesFile = rootProject.file("key.properties")
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                storeFile = rootProject.file(keystoreProperties["storeFile"] as String)
                storePassword = keystoreProperties["storePassword"] as String
                keyAlias = keystoreProperties["keyAlias"] as String
                keyPassword = keystoreProperties["keyPassword"] as String
            }
        }
    }
    buildTypes {
        release {
            signingConfig = if (keystorePropertiesFile.exists()) {
                signingConfigs.getByName("release")
            } else {
                null
            }
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }
}
```

Adapt the snippet to the current file structure; keep secrets out of version control and CI logs. Then rebuild:

```powershell
.\gradlew.bat clean :app:assembleRelease :app:bundleRelease --console=plain
```

Gradle produces signed `app/build/outputs/apk/release/app-release.apk` and `app/build/outputs/bundle/release/app-release.aab` when the signing config is present. Verify with `apksigner verify --verbose --print-certs <apk>` (or `jarsigner -verify -verbose -certs <aab>`).

### 4.3 Option B — Manual signing of the existing unsigned artifacts

Only if you prefer not to edit Gradle configuration. Use build-tools (`zipalign.exe`, `apksigner.bat`) and JDK (`jarsigner.exe`), with real paths/credentials:

```powershell
$bt = "C:\Users\<user>\AppData\Local\Android\Sdk\build-tools\37.0.0"

# APK: align then sign
& "$bt\zipalign.exe" -p -f 4 app\build\outputs\apk\release\app-release-unsigned.apk app\build\outputs\apk\release\app-release-aligned.apk
& "$bt\apksigner.bat" sign --ks "$env:USERPROFILE\soet-connect-upload.jks" --ks-key-alias soet-connect-upload --out app\build\outputs\apk\release\app-release-signed.apk app\build\outputs\apk\release\app-release-aligned.apk
& "$bt\apksigner.bat" verify --verbose --print-certs app\build\outputs\apk\release\app-release-signed.apk

# AAB: JAR-sign with the upload key
jarsigner -keystore "$env:USERPROFILE\soet-connect-upload.jks" -signedjar app\build\outputs\bundle\release\app-release-signed.aab app\build\outputs\bundle\release\app-release.aab soet-connect-upload
jarsigner -verify -verbose -certs app\build\outputs\bundle\release\app-release-signed.aab
```

Prefer Option A for repeatable signed builds. For Google Play, upload the signed `.aab`, enroll in **Play App Signing** (Google manages the app signing key; keep the upload key private), and never use the Android debug key for Play uploads.

### 4.4 Release checklist before any distribution

1. Bump `versionCode`/`versionName` in `app/build.gradle.kts` for every Play upload.
2. Configure real signing per §4 and confirm the signed artifact verifies with your upload certificate (not Android Debug).
3. Complete all production blockers in `docs/GOOGLE_PLAY_READINESS.md` (website/college written permission, hosted privacy policy + in-app link, UMP consent/privacy options, real AdMob IDs/account/`app-ads.txt`, Play Ads/Data safety/target-audience declarations, test-device-only ad testing).
4. Confirm production ads remain disabled until those are complete; current release artifacts use demo/test IDs and are **not** production-ready. Never use live ads for testing or click live ads.
5. Run `clean :app:assembleRelease :app:bundleRelease :app:testDebugUnitTest :app:lintDebug :app:lintRelease` and test the signed release on real devices (including Android 8.0) before uploading to an internal testing track.
6. If enabling R8/minification later, test the minified release thoroughly and add only required keep rules in `app/proguard-rules.pro`; current release has minification disabled.
7. Do not publish a listing that claims official institutional affiliation/endorsement without written permission.
