#!/usr/bin/env node
/**
 * Chrome Web Store upload/publish helper for the verified release ZIP.
 *
 * Safe by default:
 *   node scripts/cws.mjs                    # dry run: validates ZIP, checksum and config, sends nothing
 *   node scripts/cws.mjs --upload           # upload the ZIP as a draft (does not publish)
 *   node scripts/cws.mjs --upload --publish # upload the ZIP and submit it for publishing
 *
 * Credentials come from environment variables (a local .env file is loaded if
 * present; it is gitignored):
 *   CWS_EXTENSION_ID  32-character Chrome Web Store item ID
 *   CWS_CLIENT_ID     Google OAuth client ID
 *   CWS_CLIENT_SECRET Google OAuth client secret
 *   CWS_REFRESH_TOKEN OAuth refresh token with the Chrome Web Store API scope
 *   CWS_PUBLISH_TARGET  optional: "trustedTesters" to publish to testers only
 *
 * Nothing is ever logged except HTTP status codes, Google's error codes and
 * the ZIP metadata. Tokens and secrets stay in memory.
 */
import { createHash } from 'node:crypto';
import { existsSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { strFromU8, unzipSync } from 'fflate';
import { readPackageVersion } from './lib/version.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const RELEASE_DIR = path.join(ROOT, 'release');
const TOKEN_URL = 'https://oauth2.googleapis.com/token';
const API_BASE = 'https://www.googleapis.com/chromewebstore/v1.1/items';
const REQUIRED_ENV = ['CWS_EXTENSION_ID', 'CWS_CLIENT_ID', 'CWS_CLIENT_SECRET', 'CWS_REFRESH_TOKEN'];

const USAGE = `Usage: node scripts/cws.mjs [--upload] [--upload --publish] [--zip <path>]

Without flags this is a dry run: it verifies the release ZIP and reports whether
credentials are configured, without making any network request.

Flags:
  --upload           Upload the ZIP to the Chrome Web Store as a draft.
  --publish          Also submit the uploaded draft for publishing (requires --upload).
  --zip <path>       Use a specific ZIP instead of release/tabpilot-v<version>-chrome.zip.

Environment: ${REQUIRED_ENV.join(', ')} (never committed; .env is gitignored).
Optional: CWS_PUBLISH_TARGET=trustedTesters to publish to trusted testers only.`;

const KB = (bytes) => `${(bytes / 1024).toFixed(2)} KB`;
const sha256 = (bytes) => createHash('sha256').update(bytes).digest('hex');

function parseArgs(argv) {
  const flags = { upload: false, publish: false, help: false, zip: null };
  for (let index = 0; index < argv.length; index += 1) {
    const arg = argv[index];
    if (arg === '--upload') flags.upload = true;
    else if (arg === '--publish') flags.publish = true;
    else if (arg === '--help' || arg === '-h') flags.help = true;
    else if (arg === '--zip') {
      flags.zip = argv[index + 1];
      index += 1;
      if (!flags.zip) throw new Error('--zip requires a file path.');
    } else {
      throw new Error(`Unknown argument: ${arg}`);
    }
  }
  if (flags.publish && !flags.upload) {
    throw new Error('--publish requires --upload so the freshly built ZIP is the file submitted.');
  }
  return flags;
}

function verifyZip(zipPath, version) {
  if (!existsSync(zipPath)) {
    throw new Error(`Release ZIP not found: ${path.relative(ROOT, zipPath)}. Run "npm run package" first.`);
  }
  const bytes = readFileSync(zipPath);
  const name = path.basename(zipPath);
  const digest = sha256(bytes);

  const sumsPath = path.join(RELEASE_DIR, 'SHA256SUMS.txt');
  if (existsSync(sumsPath)) {
    const line = readFileSync(sumsPath, 'utf8')
      .split(/\r?\n/)
      .map((entry) => entry.trim())
      .find((entry) => entry.endsWith(`  ${name}`));
    if (!line) throw new Error(`SHA256SUMS.txt has no entry for ${name}. Re-run "npm run package".`);
    if (line.split(/\s+/)[0] !== digest) {
      throw new Error(`ZIP checksum does not match SHA256SUMS.txt for ${name}. Re-run "npm run package".`);
    }
  } else {
    throw new Error('release/SHA256SUMS.txt is missing. Run "npm run package" first.');
  }

  let entries;
  try {
    entries = unzipSync(new Uint8Array(bytes));
  } catch (error) {
    throw new Error(
      `ZIP could not be read: ${error instanceof Error ? error.message : String(error)}`,
      { cause: error },
    );
  }
  const names = Object.keys(entries);
  if (!names.includes('manifest.json')) throw new Error('ZIP must contain manifest.json at its root.');
  if (names.some((entry) => entry.endsWith('.map'))) throw new Error('ZIP must not contain source maps.');
  if (names.some((entry) => entry.startsWith('/') || entry.includes('\\') || entry.split('/').includes('..'))) {
    throw new Error('ZIP contains an unsafe entry path.');
  }
  let manifest;
  try {
    manifest = JSON.parse(strFromU8(entries['manifest.json']));
  } catch {
    throw new Error('ZIP manifest.json is not valid JSON.');
  }
  if (manifest.manifest_version !== 3) throw new Error('ZIP manifest is not Manifest V3.');
  if (manifest.version !== version) {
    throw new Error(
      `ZIP manifest version "${String(manifest.version)}" does not match package.json "${version}". Rebuild and re-package.`,
    );
  }
  return { bytes, digest, name };
}

function readConfig() {
  const config = {};
  for (const key of REQUIRED_ENV) config[key] = (process.env[key] ?? '').trim();
  const missing = REQUIRED_ENV.filter((key) => config[key].length === 0);
  if (config.CWS_EXTENSION_ID && !/^[a-p]{32}$/.test(config.CWS_EXTENSION_ID)) {
    throw new Error('CWS_EXTENSION_ID must be a 32-character Chrome extension ID (letters a-p).');
  }
  const publishTarget = (process.env.CWS_PUBLISH_TARGET ?? '').trim();
  if (publishTarget && publishTarget !== 'trustedTesters') {
    throw new Error('CWS_PUBLISH_TARGET, when set, must be "trustedTesters".');
  }
  return { config, missing, publishTarget };
}

async function requestJson(url, options, label) {
  let response;
  try {
    response = await fetch(url, { ...options, signal: AbortSignal.timeout(90_000) });
  } catch (error) {
    const cause = error?.cause?.message ?? error?.message ?? String(error);
    throw new Error(`${label} request failed: ${cause}`, { cause: error });
  }
  const text = await response.text();
  let body = null;
  if (text) {
    try {
      body = JSON.parse(text);
    } catch {
      body = null;
    }
  }
  if (!response.ok) {
    // Only print structured Google error fields — never headers or tokens.
    const parts = [];
    if (body && typeof body === 'object') {
      if (typeof body.error === 'string') parts.push(body.error);
      if (typeof body.error_description === 'string') parts.push(body.error_description);
      if (typeof body.error?.message === 'string') parts.push(body.error.message);
      if (Array.isArray(body.itemError)) {
        for (const item of body.itemError) {
          const detail = [item?.error_code, item?.error_detail ?? item?.message].filter(Boolean).join(': ');
          if (detail) parts.push(detail);
        }
      }
    }
    const suffix = parts.length > 0 ? `: ${parts.join('; ')}` : '';
    throw new Error(`${label} failed (HTTP ${response.status})${suffix}`);
  }
  return body;
}

async function uploadZip({ zip, config }) {
  const tokenForm = new URLSearchParams({
    client_id: config.CWS_CLIENT_ID,
    client_secret: config.CWS_CLIENT_SECRET,
    refresh_token: config.CWS_REFRESH_TOKEN,
    grant_type: 'refresh_token',
  });
  const token = await requestJson(
    TOKEN_URL,
    {
      method: 'POST',
      headers: { 'content-type': 'application/x-www-form-urlencoded' },
      body: tokenForm.toString(),
    },
    'OAuth token exchange',
  );
  const accessToken = token?.access_token;
  if (typeof accessToken !== 'string' || accessToken.length === 0) {
    throw new Error('OAuth token exchange returned no access_token.');
  }

  const uploadUrl = `${API_BASE}/${encodeURIComponent(config.CWS_EXTENSION_ID)}?uploadType=media`;
  const upload = await requestJson(
    uploadUrl,
    {
      method: 'PUT',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        'x-goog-api-version': '2',
        'content-type': 'application/zip',
      },
      body: new Uint8Array(zip.bytes),
    },
    'Chrome Web Store upload',
  );
  const itemErrors = Array.isArray(upload?.itemError) ? upload.itemError : [];
  if (upload?.uploadState !== 'SUCCESS') {
    const detail = itemErrors
      .map((item) => [item?.error_code, item?.error_detail ?? item?.message].filter(Boolean).join(': '))
      .filter(Boolean)
      .join('; ');
    throw new Error(
      `Chrome Web Store upload did not succeed (uploadState=${String(upload?.uploadState ?? 'unknown')}${detail ? `; ${detail}` : ''}).`,
    );
  }
  console.log(`✓ Uploaded ${zip.name} (${KB(zip.bytes.length)}) — uploadState: SUCCESS`);
  return accessToken;
}

async function publishDraft({ accessToken, config, publishTarget }) {
  const url = new URL(`${API_BASE}/${encodeURIComponent(config.CWS_EXTENSION_ID)}/publish`);
  if (publishTarget) url.searchParams.set('publishTarget', publishTarget);
  const result = await requestJson(
    url.toString(),
    {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${accessToken}`,
        'x-goog-api-version': '2',
        'content-length': '0',
      },
    },
    'Chrome Web Store publish',
  );
  const statuses = Array.isArray(result?.status) ? result.status.filter((s) => typeof s === 'string') : [];
  if (!statuses.includes('OK')) {
    const detail = Array.isArray(result?.statusDetail)
      ? result.statusDetail.filter((entry) => typeof entry === 'string').join('; ')
      : '';
    throw new Error(
      `Chrome Web Store publish was not accepted (status: ${statuses.join(', ') || 'none'}${detail ? `; ${detail}` : ''}).`,
    );
  }
  console.log(`✓ Publish accepted — status: ${statuses.join(', ')}`);
  console.log(
    `  Target: ${publishTarget ? `${publishTarget} (trusted testers)` : 'default (public store listing)'}. ` +
      'The item now goes through Chrome Web Store review.',
  );
}

async function main() {
  // Load .env for local convenience; existing environment variables win.
  const envFile = path.join(ROOT, '.env');
  if (existsSync(envFile) && typeof process.loadEnvFile === 'function') {
    process.loadEnvFile(envFile);
  }

  const flags = parseArgs(process.argv.slice(2));
  if (flags.help) {
    console.log(USAGE);
    return;
  }

  const version = readPackageVersion(ROOT);
  const zipPath = flags.zip
    ? path.resolve(process.cwd(), flags.zip)
    : path.join(RELEASE_DIR, `tabpilot-v${version}-chrome.zip`);
  const zip = verifyZip(zipPath, version);
  const { config, missing, publishTarget } = readConfig();

  const mode = !flags.upload ? 'dry-run' : flags.publish ? 'upload + publish' : 'upload';
  console.log(`Chrome Web Store deployment — TabPilot ${version}`);
  console.log(`  mode:     ${mode}`);
  console.log(
    `  ZIP:      ${path.relative(ROOT, zipPath)} (${KB(zip.bytes.length)}, sha256 ${zip.digest.slice(0, 16)}…, manifest version ${version})`,
  );
  console.log(`  checksum: matches release/SHA256SUMS.txt; archive structure verified`);
  console.log(
    `  config:   ${REQUIRED_ENV.length - missing.length}/${REQUIRED_ENV.length} required environment variables set` +
      (missing.length > 0 ? ` (missing: ${missing.join(', ')})` : ''),
  );
  if (config.CWS_EXTENSION_ID) {
    console.log(`  item ID:  ${config.CWS_EXTENSION_ID}`);
  }
  if (publishTarget) console.log(`  target:   ${publishTarget}`);

  if (!flags.upload) {
    console.log('  Dry run — no request was sent to Google.');
    if (missing.length > 0) {
      console.log('  Set the credentials above (see .env.example) before using --upload or --publish.');
    }
    return;
  }

  if (missing.length > 0) {
    throw new Error(`Missing required environment variables: ${missing.join(', ')}.`);
  }

  const accessToken = await uploadZip({ zip, config });
  if (!flags.publish) {
    console.log('  Draft uploaded but not published. Re-run with "--upload --publish" (or publish from the Developer Dashboard) when ready.');
    return;
  }
  await publishDraft({ accessToken, config, publishTarget });
}

main().catch((error) => {
  console.error(`✗ ${error instanceof Error ? error.message : String(error)}`);
  process.exit(1);
});
