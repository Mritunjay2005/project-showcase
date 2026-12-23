# Chrome Web Store Deployment

Everything needed to publish TabPilot is prepared in this repository. **Nothing
is uploaded or published automatically.** Uploads and publishes happen only when
you explicitly run the manual workflow or the CLI with the upload/publish flags.

## 1. Prepare the listing

Use the copy and assets in the repository:

| Store field | Source |
| --- | --- |
| Item name | `TabPilot` |
| Summary / short description | `store/LISTING.md` |
| Detailed description | `store/LISTING.md` |
| Category | Productivity |
| Language | English |
| Store icon (128×128) | `store/icon-128.png` |
| Screenshots (1280×800, up to 5) | `store/screenshot-1-workspaces.png`, `store/screenshot-2-duplicates.png`, `store/screenshot-3-settings.png` |
| Small promo tile (440×280) | `store/promo-small-440x280.png` |
| Marquee promo tile (1400×560) | `store/promo-marquee-1400x560.png` |
| Privacy policy | `store/PRIVACY.md` (host it at a public URL and paste the link into the listing) |
| Permission justifications | `store/LISTING.md` → Permissions justification |
| Remote code declaration | No, I am not using remote code |
| Data usage disclosures | TabPilot does not collect or transmit user data; see below |

Verify all assets exist with the required dimensions:

```bash
npm run check:store
```

Regenerate them from the real built extension after UI changes:

```bash
npm run build
npm run store:assets
```

## 2. Create the Chrome Web Store item

1. Register as a Chrome Web Store developer (one-time fee) at
   <https://chrome.google.com/webstore/devconsole>.
2. In the Developer Dashboard, click **New item** and upload the verified release
   ZIP (`release/tabpilot-v<version>-chrome.zip`). You can also upload it later
   through the API.
3. Fill in the **Store listing** tab using `store/LISTING.md` and the assets
   above.
4. Fill in the **Privacy practices** tab:
   - **Single purpose:** save browser windows as workspaces and close duplicate
     tabs, locally on the device.
   - **Permissions justification:** see `store/LISTING.md`.
   - **Data usage:** TabPilot does not collect, use, or transmit user data. Check
     the certification boxes truthfully and confirm the limited-use disclosures.
   - **Privacy policy URL:** link to a hosted copy of `store/PRIVACY.md`.
   - **Remote code:** declare that no remote code is used.
5. Complete the **Distribution** and **Test instructions** sections. Suggested
   test instructions are in `store/LISTING.md`.
6. Save the draft. **Do not click Publish until you have reviewed everything.**

After the first manual upload, note the 32-character **item ID** shown in the
Developer Dashboard URL for the item. You will need it as `CWS_EXTENSION_ID`.

## 3. Set up Chrome Web Store API credentials

The CLI and workflow use OAuth 2.0 with a refresh token.

1. Open the [Google Cloud Console](https://console.cloud.google.com/) and create
   (or select) a project.
2. Under **APIs & Services → Library**, enable **Chrome Web Store API**.
3. Configure the **OAuth consent screen** (External is fine; add your own Google
   account as a test user if the app is in testing). Add the scope
   `https://www.googleapis.com/auth/chromewebstore`.
4. Under **APIs & Services → Credentials**, create an **OAuth client ID** of type
   **Web application** (or Desktop app). Add `https://developers.google.com/oauthplayground`
   as an authorized redirect URI if you use the OAuth Playground for the next
   step.
5. Obtain a **refresh token** for the publishing Google account. One way is the
   [OAuth 2.0 Playground](https://developers.google.com/oauthplayground/):
   - Click the gear icon → check **Use your own OAuth credentials** → paste your
     client ID and client secret.
   - In Step 1, enter the scope
     `https://www.googleapis.com/auth/chromewebstore` and authorize.
   - In Step 2, exchange the authorization code for tokens and copy the
     **refresh token**.
6. Store the four values:

| Variable | Description |
| --- | --- |
| `CWS_EXTENSION_ID` | 32-character item ID from the Developer Dashboard (letters `a`–`p`) |
| `CWS_CLIENT_ID` | Google OAuth client ID |
| `CWS_CLIENT_SECRET` | Google OAuth client secret |
| `CWS_REFRESH_TOKEN` | OAuth refresh token with the `chromewebstore` scope |

Optional: `CWS_PUBLISH_TARGET=trustedTesters` publishes to trusted testers
instead of the public listing.

> **Never commit these values.** For local use, copy `.env.example` to `.env`
> (gitignored) and fill it in. For GitHub Actions, add them as repository
> secrets. `.env`, `client_secret*.json`, token caches and key files are
> gitignored.

## 4. Local upload and publish (optional)

```bash
npm run release:prepare      # verify, test, build, package
npm run cws                  # dry run: validates ZIP/checksum/config; sends nothing
npm run cws:upload           # upload ZIP as a draft; does NOT publish
npm run cws:publish          # upload and submit for publishing
```

The script:

- loads `.env` if present (existing environment variables take precedence) and
  never logs secrets or tokens;
- verifies `release/tabpilot-v<version>-chrome.zip` against `SHA256SUMS.txt`,
  checks the ZIP structure, MV3 manifest, version match and absence of source
  maps before sending anything;
- exchanges the refresh token at `https://oauth2.googleapis.com/token`, uploads
  with `PUT https://www.googleapis.com/upload/chromewebstore/v1.1/items/<id>?uploadType=media`,
  and with `--publish` calls `POST https://www.googleapis.com/chromewebstore/v1.1/items/<id>/publish`
  (optionally `?publishTarget=trustedTesters`);
- reports only HTTP status codes, Google error codes and ZIP metadata.

## 5. GitHub Actions workflow (recommended)

`.github/workflows/chrome-web-store.yml` is manual only (`workflow_dispatch`)
with a `mode` input:

| Mode | Behavior |
| --- | --- |
| `dry-run` (default) | Runs every check, packages the ZIP and uploads it as a workflow artifact. Sends nothing to Google. |
| `upload` | After `chrome-web-store` environment approval, uploads the ZIP as a draft. Does not publish. |
| `publish` | After approval, uploads the ZIP and submits it for publishing. Goes through Chrome Web Store review. |

Setup:

1. Create the GitHub environment `chrome-web-store` (**Settings → Environments**)
   and add required reviewers.
2. Add repository secrets `CWS_EXTENSION_ID`, `CWS_CLIENT_ID`,
   `CWS_CLIENT_SECRET`, `CWS_REFRESH_TOKEN` (**Settings → Secrets and variables →
   Actions**).
3. Optionally add a repository variable `CWS_PUBLISH_TARGET` set to
   `trustedTesters`.
4. Run **Actions → Chrome Web Store → Run workflow**, choose the mode, and
   approve the deploy job when prompted (for `upload`/`publish`).

The `deploy` job re-verifies the downloaded ZIP against `SHA256SUMS.txt` before
running `scripts/cws.mjs`.

## 6. After publishing

- Chrome Web Store review can take hours to several days. The API publish call
  returns `OK` when the submission is accepted, not when review finishes.
- For each later release: bump the version, update `CHANGELOG.md`, run
  `npm run release:prepare`, commit and tag, then run the workflow with `upload`
  or `publish` as appropriate. The ZIP manifest version must match
  `package.json`, and the store rejects versions that are not greater than the
  currently published one.
- Update the listing screenshots with `npm run store:assets` if the UI changed,
  and review them visually before uploading.

## Troubleshooting

| Symptom | Likely cause |
| --- | --- |
| `Missing required environment variables` | Credentials are not set in `.env`/environment or GitHub secrets. |
| `OAuth token exchange failed` | Wrong client ID/secret, expired/revoked refresh token, or missing Chrome Web Store API enablement. If the OAuth consent screen is in **Testing**, refresh tokens expire after 7 days — publish the app or re-authorize. |
| `Chrome Web Store upload did not succeed` | Invalid ZIP, version not incremented, or manifest/permission policy issue — the Google error code is printed. |
| `ZIP manifest version ... does not match` | Run `npm run build && npm run package` after changing the version. |
| `--publish requires --upload` | Publish always uploads the freshly built ZIP first; pass both flags. |
