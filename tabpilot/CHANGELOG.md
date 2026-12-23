# Changelog

All notable changes to TabPilot are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to Chrome-compatible integer versions (for example
`1.0.0`, `1.1.0`, `2.0.0`). Versions are managed from `package.json` — see
[docs/RELEASE.md](docs/RELEASE.md).

## [Unreleased]

## [1.0.0] - 2026-12-20

First public release.

### Added

- **Saved workspaces** — save every tab in the current window as a named workspace,
  with tab order, titles and pinned state preserved.
- **Restore anywhere** — restore a workspace into a new window or append it to the
  current window. Optional lazy restore (on by default for 7+ tabs) keeps only the
  first tab loaded and discards the rest until you click them.
- **Instant search** — filter workspaces by name, saved tab title or URL; expand a
  card to load its saved tabs on demand.
- **Duplicate tab finder** — groups duplicate tabs across all windows while ignoring
  common tracking parameters (`utm_*`, `fbclid`, `gclid`, …) and plain `#anchors`.
  You choose which tabs to keep; pinned tabs are protected from closing by
  default. The toolbar badge shows how many redundant tabs can be closed right
  now.
- **Backup and restore** — export all workspaces as plain JSON and import them back
  with validation and confirmation; optionally clear all TabPilot data.
- **Settings** — toggle the toolbar badge, lazy restore, and pinned-tab handling,
  with live storage usage.
- **Local-only privacy** — no accounts, no analytics, no network requests, no host
  permissions, no content scripts. Only `storage` and `tabs` permissions are used.
- **Chrome Web Store assets** — 128×128 store icon, three 1280×800 screenshots,
  440×280 promo tile and 1400×560 marquee generated from the real built extension.
- **Release tooling** — single-source version management, production build
  verification, deterministic release ZIP packaging with SHA-256 checksums,
  Chrome Web Store upload/publish helper (dry-run by default), and manual GitHub
  Actions workflows for CI, GitHub Releases and Chrome Web Store deployment.
