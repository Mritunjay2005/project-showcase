# TabPilot Privacy Policy

**Effective date:** December 20, 2026

TabPilot is a Chrome extension that saves browser windows as named workspaces, restores them later, and finds and closes duplicate tabs. This policy explains what data TabPilot handles and how.

## Summary

> **TabPilot does not collect, transmit, sell, or share any user data.**
> There is no backend server, no account system, no analytics, no advertising, and no network communication of any kind. Everything the extension stores stays in your browser profile on your device.

## What TabPilot stores on your device

Using Chrome's `chrome.storage.local` API, TabPilot stores only:

- **Workspaces you save:** the workspace name, creation/update timestamps, and for each saved tab its URL, title, and whether it was pinned.
- **Your settings:** toolbar badge visibility, lazy restore preference, and pinned-tab handling preference.
- **Basic metadata:** schema version and installation timestamp.

This data is stored locally by Chrome. It is not encrypted by TabPilot (Chrome does not encrypt `chrome.storage.local`), and it is visible to anyone who has access to your browser profile. Do not save sensitive URLs on a shared device.

## What TabPilot reads

- **Tabs (`tabs` permission):** TabPilot reads the URLs, titles, pinned state, window membership, active state and tab order of open tabs to save windows, restore workspaces, and detect duplicate tabs across windows. This information is processed locally and is only persisted when you explicitly save a workspace.
- **Extension storage (`storage` permission):** used to store and retrieve the data described above.

TabPilot does not request host permissions, does not inject content scripts, and does not read or modify the content of web pages.

## What TabPilot does not do

- No data is sent to the developer or any third party.
- No analytics, crash reporting, telemetry, advertising or tracking.
- No remote code is loaded or executed.
- No data is sold, rented, or shared.
- No account, email address, or payment information is collected.
- The extension is disabled in Incognito windows.

## Export, import and deletion

You can export all saved workspaces to a JSON file at any time from Settings. That file is created locally by your browser and contains the workspace data described above; you control where it is stored and shared. Importing a file validates it locally before replacing your saved workspaces. You can delete all TabPilot data at any time from Settings → **Delete all TabPilot data**, or by removing the extension (which deletes its local storage).

## Permissions

| Permission | Why it is needed |
|---|---|
| `storage` | Save workspaces and settings locally on your device. |
| `tabs` | Read open tabs to save/restore windows and find duplicates; create, discard and close tabs when you ask. |

## Changes to this policy

If a future version of TabPilot changes how it handles data, this policy will be updated before that version is published, and the effective date above will be revised. Any change that introduces data collection would be opt-in and clearly disclosed.

## Contact

Questions about this policy or TabPilot's data handling can be sent to the developer contact email listed on the TabPilot Chrome Web Store listing.

---

*TabPilot is a local-only Chrome extension.*
