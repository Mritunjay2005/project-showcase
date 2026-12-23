# Security Policy

## Supported versions

| Version | Supported |
| ------- | --------- |
| 1.x     | ✅        |

## Reporting a vulnerability

Please **do not** open a public issue for security problems. Report them privately
to the contact email shown on the TabPilot Chrome Web Store listing, or through
GitHub's private vulnerability reporting on the repository (Security → Report a
vulnerability). Include:

- the affected version (from `chrome://extensions` → TabPilot),
- a description of the issue and its impact,
- steps to reproduce or a proof of concept,
- any suggested fix.

You can expect an initial acknowledgement within a few days. Please allow time
for a fix and a Chrome Web Store update to be reviewed before public disclosure.

## Security model

TabPilot is designed to hold as little privilege and data as possible:

- **No network access.** The extension ships no remote code and makes no network
  requests. `scripts/lib/dist-check.mjs` scans every shipped JavaScript file for
  `fetch`, `XMLHttpRequest`, `WebSocket`, `EventSource`, `sendBeacon`,
  `importScripts`, `eval`, `new Function`, `document.write` and unexpected URL
  literals; `npm run check:dist` and `npm run package` fail if any are found.
- **Least privilege.** The manifest requests only `storage` and `tabs`. There are
  no host permissions, no content scripts, no `web_accessible_resources`, no
  externally connectable messaging, and no optional permissions. Incognito is
  disabled (`incognito: "not_allowed"`).
- **Explicit CSP.** `content_security_policy.extension_pages` is pinned to
  `script-src 'self'; object-src 'self'`, and the built HTML pages contain no
  inline scripts, inline styles, inline event handlers or `javascript:` URLs.
- **Trusted message boundary.** The service worker only accepts messages whose
  `sender.id` is its own extension ID, and every request is re-validated by
  `parseRequest` (known type, bounded arrays, integer ids, known boolean settings).
- **Single writer and validated imports.** All storage mutations are serialized
  through a mutex. Imported workspace ids must be canonical UUIDs (anything else
  is regenerated), imported URLs must be `http(s)`, and size/count limits are
  enforced before anything is written.
- **Local data at rest.** Workspaces live in `chrome.storage.local`, which is not
  encrypted by Chrome. Saved URLs are visible to anyone with access to the browser
  profile; do not save sensitive URLs on a shared machine.

## Secrets and release integrity

- Credentials for Chrome Web Store publishing (`CWS_*`) are read only from
  environment variables or GitHub Actions secrets. Never commit them. `.env`,
  key files, credential JSON files and token caches are gitignored.
- Release ZIPs are built only from a `dist/` that passes every structural and
  security check, contain only production extension files at the archive root,
  and are verified byte-for-byte after writing. Checksums are published in
  `SHA256SUMS.txt` alongside each release.
- Workflows never publish automatically: GitHub Releases and Chrome Web Store
  uploads/publishes are manual `workflow_dispatch` runs, default to dry-run, and
  require approval through protected GitHub environments.
