# SOET Connect — Installation Instructions (Batch 10)

> **Independent project notice:** SOET Connect is an independent app displaying the publicly accessible `https://soet.ac.in/` website. No official affiliation with or endorsement by the institution or website operator is claimed unless written permission is obtained. The app is **not published on Google Play**; no Play listing exists.

## 1. Requirements

- Android device or emulator running **Android 8.0 (API 26) or newer** (minSdk 26; targetSdk 36).
- Internet connection for loading the college website and downloading documents. Offline viewing works for already-downloaded/imported private documents.
- Free storage for the app (~19 MB debug APK download; additional space for stored documents; download workflow enforces a 50 MiB free-space reserve and 250 MiB per-file cap).
- For `adb` installs: Android SDK platform-tools (`adb`) and USB debugging enabled on the device (or an emulator/AVD).

## 2. Install the Debug APK (Signed, for Testing Only)

Current debug artifact:

`app/build/outputs/apk/debug/app-debug.apk` (18,582,214 bytes; signed with the Android Debug certificate, APK Signature Scheme v2).

### Option A — ADB

From `College-app/` with a connected device/emulator:

```powershell
adb devices -l
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

If multiple devices are connected, target one with `-s <serial>`:

```powershell
adb install -s <serial> -r app\build\outputs\apk\debug\app-debug.apk
```

Uninstall/remove app data (removes local documents/history/WebView data):

```powershell
adb uninstall in.ac.soet.connect
```

### Option B — Manual sideload

1. Copy `app\build\outputs\apk\debug\app-debug.apk` to the Android device (USB/MTP, cloud drive, etc.).
2. On the device, open the APK with a file manager and allow installing from that source/unknown apps when prompted.
3. Install and open **SOET Connect**. No storage permission prompt should appear.

Notes:
- The debug APK is **not** a production/Play build; it uses Google's demo AdMob test IDs, is debug-signed and may include debuggable WebView behavior. Do not distribute it as a production release.
- If a previous build with a different signature is installed, Android reports `INSTALL_FAILED_UPDATE_INCOMPATIBLE`; uninstall the old app first (this deletes local app documents/history) or use the same signing key.

## 3. Release APK and AAB (Not Installable As-Is)

The following Batch 10 outputs are **unsigned** and cannot be installed or published until signed with a real release/upload key (see `docs/BUILD_AND_RELEASE.md` §4):

- `app/build/outputs/apk/release/app-release-unsigned.apk` (13,839,947 bytes, unsigned) — `adb install` will fail with `INSTALL_PARSE_FAILED_NO_CERTIFICATES`/missing signature.
- `app/build/outputs/bundle/release/app-release.aab` (13,227,123 bytes, unsigned) — Play upload requires a signed AAB.

After signing with your own real upload key, install the signed release APK with `adb install -r <signed-release.apk>` or manual sideload; upload the signed AAB to Google Play (internal testing first). Do not use the debug key for Play. Current release builds also use demo/test AdMob IDs and production ads remain disabled; complete `docs/GOOGLE_PLAY_READINESS.md` before any public distribution.

## 4. First Use and Permissions

- **No separate app account:** the Website tab lets you use the website's own login/registration/session; the app does not ask for app-specific credentials.
- **Permissions:** app-declared permissions are only `INTERNET` and `ACCESS_NETWORK_STATE`; no storage, location, camera, microphone, contacts or account permission is requested. Merged SDK permissions (AdMob Advertising ID/Advertising Services, WorkManager wake/foreground, AndroidX self-permission) appear in the manifest but the app itself does not ask for runtime permissions. Document import uses the system SAF picker; sharing uses temporary `content://` grants.
- **Data:** documents, download history and WebView data stay in app-private storage and are excluded from backup/device transfer (`allowBackup=false`, data extraction rules). Uninstall or Android Settings → Clear storage removes local data.
- **Offline use:** downloaded/imported private documents can be viewed in Library/History offline. The Website tab and new downloads require network connectivity.
- **Fee receipt:** the app has no native MPOnline payment/receipt flow; fee/enrolment links open the external MPOnline site in the browser. A fee receipt can be saved in the app only if the website exposes a downloadable receipt document link (not runtime-verified).

## 5. Troubleshooting

| Issue | What to check |
|---|---|
| `adb` not found | Use the full SDK path, e.g. `C:\Users\<user>\AppData\Local\Android\Sdk\platform-tools\adb.exe`; enable USB debugging and authorize the computer on the device. |
| `adb devices` empty | Check USB cable/mode (file transfer/USB debugging), authorize RSA prompt on device; for emulator ensure an AVD is running. |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Existing app signed with a different key; uninstall it first (removes local app data) or install a build signed with the same key. |
| Release APK fails to install | Expected: `app-release-unsigned.apk` is unsigned. Sign it first using `docs/BUILD_AND_RELEASE.md`. |
| `INSTALL_FAILED_OLDER_SDK` | Device is older than Android 8.0/API 26; use a supported device/emulator. |
| Website fails to load | Check network; use Retry/pull-to-refresh; try "Open in browser"; external/offline states are expected when offline. |
| Download fails | Check network and whether the source is a supported public document/Drive link; authenticated Bearer token-protected attachments are not supported natively. See History error details and `docs/KNOWN_LIMITATIONS.md`. |
| No ad appears | Current builds use official test IDs and ads fail closed/collapse if Play Services/init/load fails; no live ads are configured. Runtime ad behavior is unverified on device. |
| No email app for support | The credits support email uses `ACTION_SENDTO mailto:`; install/configure an email app. |

For build, signing and Play-readiness steps see `docs/BUILD_AND_RELEASE.md`, `docs/TESTING.md` and `docs/GOOGLE_PLAY_READINESS.md`.
