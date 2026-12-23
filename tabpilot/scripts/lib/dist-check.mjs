import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import path from 'node:path';
import { parseChromeVersion } from './version.mjs';

/**
 * Structural, security and completeness checks for the production extension
 * directory. Shared by `npm run check:dist` and the release packager so a ZIP
 * can only be produced from a dist/ that passes every check.
 */

const ICON_SIZES = [16, 32, 48, 128];
const TOP_LEVEL_FILES = new Set(['manifest.json', 'background.js', 'options.html', 'popup.html']);
const FORBIDDEN_MANIFEST_KEYS = [
  'host_permissions',
  'optional_host_permissions',
  'optional_permissions',
  'content_scripts',
  'web_accessible_resources',
  'externally_connectable',
  'declarative_net_request',
  'chrome_url_overrides',
  'sandbox',
  'key',
  'oauth2',
  'update_url',
];
const EXPECTED_PERMISSIONS = ['storage', 'tabs'];
const EXPECTED_CSP = "script-src 'self'; object-src 'self'";

// URL literals allowed in shipped code: React's error-message documentation
// links, XML namespace identifiers and Tailwind's license header. None of
// these trigger network requests.
const ALLOWED_URL_PREFIXES = [
  'https://react.dev/errors/',
  'http://www.w3.org/',
  'https://tailwindcss.com',
];

const PNG_SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

function listFiles(dir, prefix = '') {
  const out = [];
  for (const entry of readdirSync(dir, { withFileTypes: true })) {
    const rel = prefix ? `${prefix}/${entry.name}` : entry.name;
    if (entry.isDirectory()) out.push(...listFiles(path.join(dir, entry.name), rel));
    else if (entry.isFile()) out.push(rel);
    else out.push(rel); // symlinks or other special entries are reported as unexpected files
  }
  return out.sort();
}

function pngDimensions(buf) {
  if (buf.length < 24 || !buf.subarray(0, 8).equals(PNG_SIGNATURE)) return null;
  if (buf.toString('ascii', 12, 16) !== 'IHDR') return null;
  return { width: buf.readUInt32BE(16), height: buf.readUInt32BE(20) };
}

function extractUrls(text) {
  return [...new Set(text.match(/https?:\/\/[^\s"'`<>)\\]*/g) ?? [])];
}

export function verifyDist({ distDir, expectedVersion }) {
  parseChromeVersion(expectedVersion);

  const problems = [];
  const fail = (message) => problems.push(message);

  if (!existsSync(distDir) || !statSync(distDir).isDirectory()) {
    throw new Error(`dist directory not found: ${distDir}. Run "npm run build" first.`);
  }

  const files = listFiles(distDir);
  const fileSet = new Set(files);
  const fileSizes = new Map();
  for (const rel of files) {
    try {
      fileSizes.set(rel, statSync(path.join(distDir, rel)).size);
    } catch {
      fail(`File is not readable: ${rel}`);
      fileSizes.set(rel, 0);
    }
  }

  // ---- File layout ---------------------------------------------------------
  for (const rel of files) {
    const parts = rel.split('/');
    const ext = path.extname(rel).toLowerCase();

    if (parts.some((part) => part.startsWith('.') || part === '')) {
      fail(`Unexpected hidden or empty path segment: ${rel}`);
      continue;
    }
    if (ext === '.map') {
      fail(`Source map must not be shipped: ${rel}`);
      continue;
    }
    if (/\.(ts|tsx|mts|cts|jsx|mjs|cjs|md|txt|log)$/i.test(ext)) {
      fail(`Development or documentation file must not be shipped: ${rel}`);
      continue;
    }
    if (/\.json$/i.test(rel) && rel !== 'manifest.json') {
      fail(`Unexpected JSON file in dist: ${rel}`);
      continue;
    }

    if (parts.length === 1) {
      if (!TOP_LEVEL_FILES.has(rel)) fail(`Unexpected top-level file: ${rel}`);
    } else if (parts.length === 2 && parts[0] === 'icons') {
      if (!/^icon(16|32|48|128)\.png$/.test(parts[1])) fail(`Unexpected icon file: ${rel}`);
    } else if (parts.length === 2 && parts[0] === 'assets') {
      if (!/\.(js|css)$/i.test(parts[1])) fail(`Unexpected asset type: ${rel}`);
    } else {
      fail(`Unexpected file in dist: ${rel}`);
    }
  }
  for (const required of TOP_LEVEL_FILES) {
    if (!fileSet.has(required)) fail(`Missing required file: ${required}`);
  }
  if (!files.some((f) => f.startsWith('assets/'))) fail('Missing built assets in assets/');

  // ---- manifest.json -------------------------------------------------------
  let manifest = null;
  if (fileSet.has('manifest.json')) {
    try {
      manifest = JSON.parse(readFileSync(path.join(distDir, 'manifest.json'), 'utf8'));
    } catch (error) {
      fail(`manifest.json is not valid JSON: ${error instanceof Error ? error.message : String(error)}`);
    }
  }

  if (manifest) {
    const m = manifest;
    if (m.manifest_version !== 3) fail(`manifest_version must be 3 (found ${String(m.manifest_version)})`);
    if (m.name !== 'TabPilot') fail(`Unexpected extension name: ${String(m.name)}`);
    if (m.version !== expectedVersion) {
      fail(`manifest version "${String(m.version)}" does not match package.json version "${expectedVersion}"`);
    } else {
      try {
        parseChromeVersion(String(m.version));
      } catch (error) {
        fail(error instanceof Error ? error.message : String(error));
      }
    }
    if (typeof m.description !== 'string' || m.description.length === 0) {
      fail('manifest description is missing');
    } else if (m.description.length > 132) {
      fail(`manifest description is ${m.description.length} chars; Chrome Web Store limit is 132`);
    }
    if (!/^\d+(\.\d+){0,3}$/.test(String(m.minimum_chrome_version ?? ''))) {
      fail('minimum_chrome_version is missing or malformed');
    } else if (Number(String(m.minimum_chrome_version).split('.')[0]) < 116) {
      fail(`minimum_chrome_version must be >= 116 (found ${String(m.minimum_chrome_version)})`);
    }

    if (!Array.isArray(m.permissions) || JSON.stringify(m.permissions) !== JSON.stringify(EXPECTED_PERMISSIONS)) {
      fail(
        `permissions must be exactly ${JSON.stringify(EXPECTED_PERMISSIONS)} (found ${JSON.stringify(m.permissions)})`,
      );
    }
    for (const key of FORBIDDEN_MANIFEST_KEYS) {
      if (key in m) fail(`Manifest key "${key}" is not allowed in this distribution`);
    }
    if (m.incognito !== 'not_allowed') fail('incognito must be "not_allowed"');

    const csp = m.content_security_policy;
    if (!csp || typeof csp !== 'object') {
      fail('content_security_policy must be declared explicitly');
    } else {
      if (csp.extension_pages !== EXPECTED_CSP) {
        fail(`content_security_policy.extension_pages must be "${EXPECTED_CSP}" (found "${String(csp.extension_pages)}")`);
      }
      if ('sandbox' in csp) fail('content_security_policy.sandbox is not allowed');
    }

    if (!m.background || m.background.service_worker !== 'background.js' || m.background.type !== 'module') {
      fail('background must declare the module service worker "background.js"');
    }
    if (!m.action || m.action.default_popup !== 'popup.html') {
      fail('action.default_popup must be "popup.html"');
    }
    if (!m.options_ui || m.options_ui.page !== 'options.html' || m.options_ui.open_in_tab !== true) {
      fail('options_ui must open "options.html" in a tab');
    }

    for (const [label, map] of [
      ['icons', m.icons],
      ['action.default_icon', m.action?.default_icon],
    ]) {
      if (!map || typeof map !== 'object') {
        fail(`manifest.${label} is missing`);
        continue;
      }
      for (const size of ICON_SIZES) {
        const expected = `icons/icon${size}.png`;
        if (map[String(size)] !== expected) {
          fail(`manifest.${label}["${size}"] must be "${expected}" (found ${String(map[String(size)])})`);
        }
      }
      const extra = Object.keys(map).filter((k) => !ICON_SIZES.map(String).includes(k));
      if (extra.length > 0) fail(`manifest.${label} has unexpected sizes: ${extra.join(', ')}`);
    }
  }

  // ---- Icons ---------------------------------------------------------------
  for (const size of ICON_SIZES) {
    const rel = `icons/icon${size}.png`;
    if (!fileSet.has(rel)) {
      fail(`Missing icon: ${rel}`);
      continue;
    }
    const buf = readFileSync(path.join(distDir, rel));
    const dims = pngDimensions(buf);
    if (!dims) fail(`${rel} is not a valid PNG`);
    else if (dims.width !== size || dims.height !== size) {
      fail(`${rel} must be ${size}x${size} (found ${dims.width}x${dims.height})`);
    }
  }

  // ---- HTML pages ----------------------------------------------------------
  const htmlFiles = ['popup.html', 'options.html'].filter((rel) => fileSet.has(rel));
  for (const rel of htmlFiles) {
    const html = readFileSync(path.join(distDir, rel), 'utf8');
    const scripts = [...html.matchAll(/<script\b([^>]*)>([\s\S]*?)<\/script>/gi)];
    const links = [...html.matchAll(/<link\b([^>]*)>/gi)];
    let scriptCount = 0;
    let stylesheetCount = 0;

    if (scripts.length === 0) fail(`${rel} does not load any script`);
    for (const [, attrs, body] of scripts) {
      if (body.trim().length > 0) fail(`${rel} contains an inline script (forbidden by MV3 CSP)`);
      const src = /\bsrc\s*=\s*"([^"]*)"/.exec(attrs ?? '')?.[1];
      if (!src) {
        fail(`${rel} has a script without src`);
        continue;
      }
      scriptCount += 1;
      if (!/\btype\s*=\s*"module"/.test(attrs ?? '')) fail(`${rel} script ${src} is not type="module"`);
      if (/^(?:[a-z][a-z0-9+.-]*:|\/\/)/i.test(src)) fail(`${rel} loads a remote or non-local script: ${src}`);
      const target = src.startsWith('/') ? src.slice(1) : src;
      if (!fileSet.has(target)) fail(`${rel} references missing script: ${src}`);
    }

    for (const [, attrs] of links) {
      const href = /\bhref\s*=\s*"([^"]*)"/.exec(attrs ?? '')?.[1];
      if (!href) continue;
      if (/^(?:[a-z][a-z0-9+.-]*:|\/\/)/i.test(href)) fail(`${rel} links to a remote resource: ${href}`);
      if (/\brel\s*=\s*"[^"]*stylesheet/.test(attrs ?? '')) stylesheetCount += 1;
      const target = href.startsWith('/') ? href.slice(1) : href;
      if (!fileSet.has(target)) fail(`${rel} references missing asset: ${href}`);
    }

    if (scriptCount === 0) fail(`${rel} has no local module script`);
    if (stylesheetCount === 0) fail(`${rel} has no local stylesheet`);
    if (!/<div id="root">/.test(html)) fail(`${rel} is missing <div id="root">`);
    if (!/<title>[^<]+<\/title>/.test(html)) fail(`${rel} is missing a <title>`);
    if (/<style\b/i.test(html)) fail(`${rel} contains an inline <style> block`);
    if (/<base\b/i.test(html)) fail(`${rel} contains a <base> element`);
    if (/\son[a-z]+\s*=/i.test(html)) fail(`${rel} contains an inline event handler attribute`);
    if (/javascript:/i.test(html)) fail(`${rel} contains a javascript: URL`);
    if (/https?:\/\//i.test(html)) fail(`${rel} contains an http(s) URL`);
  }

  // ---- Scripts, styles and source maps ------------------------------------
  for (const rel of files) {
    if (!/\.(js|css)$/i.test(rel)) continue;
    let text;
    try {
      text = readFileSync(path.join(distDir, rel), 'utf8');
    } catch {
      fail(`Could not read ${rel}`);
      continue;
    }

    if (text.includes('sourceMappingURL=')) fail(`${rel} references a source map`);

    if (rel.endsWith('.js')) {
      // Every shipped script must stay free of dynamic code and network APIs.
      const forbiddenEverywhere = [
        [/\beval\s*\(/, 'eval()'],
        [/\bnew\s+Function\b/, 'new Function'],
        [/document\.write\s*\(/, 'document.write'],
        [/\bfetch\s*\(/, 'fetch()'],
        [/\bXMLHttpRequest\b/, 'XMLHttpRequest'],
        [/\bWebSocket\b/, 'WebSocket'],
        [/\bEventSource\b/, 'EventSource'],
        [/\bsendBeacon\b/, 'sendBeacon'],
        [/\bimportScripts\s*\(/, 'importScripts()'],
      ];
      // The bundled React runtime references innerHTML internally to implement
      // its generic DOM property handling. Application code must never use it.
      const reactVendor = text.includes('react.dev/errors/');
      const forbiddenInAppCode = [
        [/\.innerHTML\b/, 'innerHTML'],
        [/\.outerHTML\b/, 'outerHTML'],
        [/insertAdjacentHTML\s*\(/, 'insertAdjacentHTML'],
        [/dangerouslySetInnerHTML/, 'dangerouslySetInnerHTML'],
      ];
      for (const [pattern, label] of [
        ...forbiddenEverywhere,
        ...(reactVendor ? [] : forbiddenInAppCode),
      ]) {
        if (pattern.test(text)) fail(`${rel} contains forbidden construct: ${label}`);
      }
    } else {
      if (/@import\b/i.test(text)) fail(`${rel} contains @import`);
      if (/expression\s*\(/i.test(text)) fail(`${rel} contains CSS expression()`);
    }

    for (const url of extractUrls(text)) {
      if (!ALLOWED_URL_PREFIXES.some((prefix) => url.startsWith(prefix))) {
        fail(`${rel} contains unexpected URL literal: ${url}`);
      }
    }
  }

  // ---- Every emitted asset should be reachable -----------------------------
  const assetFiles = files.filter((f) => f.startsWith('assets/'));
  const htmlText = htmlFiles.map((rel) => readFileSync(path.join(distDir, rel), 'utf8')).join('\n');
  for (const rel of assetFiles) {
    const base = rel.slice('assets/'.length);
    const referencedByHtml = htmlText.includes(base);
    const referencedByAsset = assetFiles.some((other) => {
      if (other === rel) return false;
      const text = readFileSync(path.join(distDir, other), 'utf8');
      return text.includes(base);
    });
    if (!referencedByHtml && !referencedByAsset) {
      fail(`Asset is not referenced by any page or chunk: ${rel}`);
    }
  }

  if (problems.length > 0) {
    const error = new Error(`dist verification failed with ${problems.length} problem(s):\n- ${problems.join('\n- ')}`);
    error.problems = problems;
    throw error;
  }

  const detailedFiles = files.map((rel) => ({ path: rel, bytes: fileSizes.get(rel) ?? 0 }));
  return {
    version: expectedVersion,
    manifest,
    files: detailedFiles,
    totalBytes: detailedFiles.reduce((sum, file) => sum + file.bytes, 0),
  };
}

export { listFiles, pngDimensions, ICON_SIZES };
