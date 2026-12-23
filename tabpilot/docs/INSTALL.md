# Installation and Updates

TabPilot requires **Chrome or Chromium 116 or newer** (declared as
`minimum_chrome_version` in the manifest). It is disabled in Incognito windows.

## Option A — Install from the Chrome Web Store (recommended for users)

1. Open the TabPilot listing on the Chrome Web Store (link will be added once the
   item is published).
2. Click **Add to Chrome** → **Add extension**.
3. Pin TabPilot: click the puzzle-piece **Extensions** icon in the toolbar, then
   the pin icon next to TabPilot.

Updates are delivered automatically by Chrome. To check for an update manually,
open `chrome://extensions`, enable **Developer mode** if needed, and click
**Update** at the top of the page.

## Option B — Install the release ZIP (unpacked, for review or testing)

Every GitHub Release provides `tabpilot-v<version>-chrome.zip` and
`SHA256SUMS.txt`.

### 1. Verify the download (optional but recommended)

**PowerShell**

```powershell
Get-FileHash .\tabpilot-v1.0.0-chrome.zip -Algorithm SHA256
Get-Content .\SHA256SUMS.txt
```

**macOS / Linux**

```bash
sha256sum -c SHA256SUMS.txt
```

The computed hash must match the line in `SHA256SUMS.txt`.

### 2. Unzip and load it in Chrome

1. Extract the ZIP to a permanent folder (for example
   `Documents\TabPilot\tabpilot-v1.0.0`). The extracted folder must contain
   `manifest.json` directly — do not extract into a nested `dist/` folder.
2. Open `chrome://extensions`.
3. Turn on **Developer mode** (top right).
4. Click **Load unpacked** and select the extracted folder.
5. Pin TabPilot to the toolbar and click its icon.

Keep the extracted folder in place: Chrome loads the extension from that folder
every time the browser starts. Deleting or moving it disables the extension.

### Updating an unpacked install

1. Verify and extract the new release ZIP into a **new** folder (or replace the
   files in the existing folder, keeping the folder path the same).
2. Open `chrome://extensions` and click the **Reload** icon on the TabPilot card.
   If you used a new folder, remove the old TabPilot entry first, then
   **Load unpacked** the new folder.

Your workspaces and settings live in `chrome.storage.local`, keyed by the
extension ID. For an unpacked install, the extension ID is derived from the
folder path; keeping the same folder path across updates preserves your data. If
the ID changes, export your workspaces first (Settings → **Export workspaces**)
and import them into the updated install (Settings → **Import from file…**).

### Updating a Chrome Web Store install

Nothing to do — Chrome updates store-installed extensions automatically. Your
workspaces and settings are preserved across updates.

## Option C — Build from source

Requires Node.js **22.13 or newer** (the tooling uses `process.loadEnvFile` and
modern Node ESM). The latest Node 22 LTS is recommended; this release was verified
on Node 22.13.1.

```bash
git clone <your-repository-url> tabpilot
cd tabpilot
npm ci
npm run build
```

Then load the generated `dist/` folder via `chrome://extensions` → **Developer
mode** → **Load unpacked**.

Useful development commands:

| Command | Purpose |
| --- | --- |
| `npm run dev` | Rebuild `dist/` on change (click Reload on the extension card) |
| `npm run typecheck` | Strict TypeScript check, no emit |
| `npm run lint` | ESLint with zero warnings allowed |
| `npm test` | Unit tests (Vitest) |
| `npm run e2e` | Real-browser smoke test with Playwright Chromium |
| `npm run verify` | Full pre-release verification |
| `npm run icons` | Regenerate extension icons (`public/icons`) |
| `npm run store:assets` | Regenerate Chrome Web Store screenshots and promo tiles |
| `npm run clean` | Remove `dist/` and `release/` |

For the end-to-end test, install Playwright's Chromium once:

```bash
npx playwright install chromium
```

Branded Chrome blocks `--load-extension`, so the E2E test uses Playwright's
bundled Chromium. Set `CHROME_PATH` to another Chromium/Chrome for Testing binary
if needed, and `HEADED=1` to watch the test run.

## First run

1. Open a few normal web pages in a window.
2. Click the TabPilot icon → **Save window** → give it a name → **Save**.
3. Open the **Duplicates** tab to see duplicate tabs across all windows.
4. Open **Settings** from the popup footer to control the badge, lazy restore,
   pinned-tab handling, backup, and data deletion.
