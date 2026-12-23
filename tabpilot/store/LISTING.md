# Chrome Web Store Listing Copy

Copy these fields into the Chrome Web Store Developer Dashboard. Keep this file
in sync with the manifest description and the actual behavior of the extension.

## Basic fields

- **Item name:** `TabPilot`
- **Summary (short description, max 132 chars):**
  `Save windows as workspaces, restore them later, and close duplicate tabs. Local-only — no accounts, no tracking.`
- **Category:** Productivity
- **Language:** English
- **Store icon:** `store/icon-128.png` (128×128)
- **Screenshots (1280×800):**
  1. `store/screenshot-1-workspaces.png` — caption: *Save any window as a named workspace and restore every tab in one click.*
  2. `store/screenshot-2-duplicates.png` — caption: *Find duplicate tabs across all windows, even with tracking parameters, and choose what to close.*
  3. `store/screenshot-3-settings.png` — caption: *Local-only by design. Export and import your workspaces whenever you like.*
- **Small promo tile:** `store/promo-small-440x280.png` (440×280)
- **Marquee promo tile:** `store/promo-marquee-1400x560.png` (1400×560)
- **Official URL / homepage:** repository URL (add after pushing to GitHub)

## Detailed description

```
TabPilot turns a cluttered browser window into a named workspace you can reopen
whenever you need it — and helps you clean up the duplicate tabs you forgot
were open.

SAVE ANY WINDOW
• Save every tab in the current window as a named workspace
• Tab order, titles and pinned state are preserved
• Restricted pages like chrome:// settings are skipped and reported

RESTORE IN ONE CLICK
• Reopen a workspace in a new window or append it to the current window
• Optional lazy restore keeps big workspaces light: only the first tab loads
  until you click the others
• Search workspaces by name, saved tab title or URL, and expand any workspace
  to preview its tabs

FIND AND CLOSE DUPLICATE TABS
• Scans all your windows for duplicate pages
• Ignores common tracking parameters (utm_*, fbclid, gclid, …) and plain
  #anchors, so the same article from a newsletter still counts as a duplicate
• You choose which tab to keep — the active or first tab is suggested
• Pinned tabs are never preselected for closing by default
• The toolbar badge shows how many redundant tabs can be closed right now

BACK UP AND MOVE YOUR DATA
• Export all workspaces as a plain JSON file
• Import a backup with validation and confirmation
• Delete all TabPilot data at any time from Settings

PRIVATE BY DESIGN
• Everything stays in your browser profile (chrome.storage.local)
• No account, no sign-in, no analytics, no ads, no network requests
• Only two permissions: storage and tabs
• No content scripts and no host permissions — TabPilot never reads or changes
  web pages

TabPilot requires Chrome 116 or newer and is disabled in Incognito windows.
```

## Permissions justification

**`storage`**
Used to save workspaces (names, saved tab URLs/titles and pinned state),
settings and the schema version in `chrome.storage.local`. Nothing is sent
off the device.

**`tabs`**
Used to read the current window's tabs when saving a workspace, to create and
restore tabs (and discard them for lazy restore), and to detect and close
duplicate tabs across windows. Tab URLs and titles are only read to provide
these features and are stored locally in workspaces you explicitly save.

**No host permissions, no content scripts.**
TabPilot does not inject scripts into pages or read/modify page content.

## Remote code

TabPilot does **not** use remote code. All JavaScript is bundled in the
extension package; the built files are verified to contain no remote script
loads, `eval`, or network APIs.

## Data usage disclosures (Privacy practices tab)

- Does TabPilot collect or use personal or sensitive user data? **No.**
  Workspaces, settings and tab metadata used for duplicate detection remain on
  the user's device and are never transmitted.
- TabPilot does not sell, transfer or use data for purposes unrelated to its
  single purpose, and does not use data for creditworthiness or lending.
- Certify the limited-use disclosures accordingly.

## Single purpose description

Save browser windows as named workspaces, restore them later, and find and close
duplicate tabs — entirely on the user's device.

## Test instructions for reviewers

1. Install the extension and pin it to the toolbar.
2. Open two or three normal web pages (for example `https://example.com`,
   `https://example.org` and `https://example.com/?utm_source=test`).
3. Click the TabPilot icon. The toolbar badge shows `1` (one duplicate tab).
4. Click **Save window**, enter a name, and click **Save**. A confirmation banner
   reports how many tabs were saved.
5. Use the search box to filter workspaces by name or saved tab title.
6. Click **Restore** on a workspace card. A new window opens with the saved tabs
   in order.
7. Open the **Duplicates** tab, review the suggested tabs to close, and click
   **Close selected (N)** → confirm.
8. Click **Settings** in the popup footer to view the options page, export or
   import workspaces as JSON, and delete all data.

No sign-in, network connection or special setup is required.

## Privacy policy

Host the text of `store/PRIVACY.md` at a public URL and enter that URL in the
Privacy practices tab.
