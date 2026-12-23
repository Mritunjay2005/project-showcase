#!/usr/bin/env node
/**
 * Builds the Chrome Web Store / GitHub Release ZIP from dist/.
 *
 * - Refuses to package unless dist/ passes every check in lib/dist-check.mjs.
 * - Puts the extension at the ZIP root (manifest.json first) with no enclosing
 *   folder, which is what the Chrome Web Store upload expects.
 * - Verifies the written archive by re-reading it: exact entry set, byte-for-byte
 *   contents, manifest version, no path traversal, and SHA-256 checksum.
 *
 * Run: npm run build && npm run package
 */
import { createHash } from 'node:crypto';
import { mkdirSync, readFileSync, rmSync, statSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { strFromU8, unzipSync, zipSync } from 'fflate';
import { verifyDist } from './lib/dist-check.mjs';
import { checkVersions } from './lib/version.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const DIST = path.join(ROOT, 'dist');
const RELEASE_DIR = path.join(ROOT, 'release');

const KB = (bytes) => `${(bytes / 1024).toFixed(2)} KB`;

try {
  const version = checkVersions(ROOT);
  const verified = verifyDist({ distDir: DIST, expectedVersion: version });

  // Deterministic archive timestamps: SOURCE_DATE_EPOCH when provided, otherwise
  // the newest input file mtime (never "now"), so identical inputs give identical ZIPs.
  const newestInputMtime = Math.max(
    ...verified.files.map((file) => statSync(path.join(DIST, file.path)).mtimeMs),
  );
  const mtime = process.env.SOURCE_DATE_EPOCH
    ? new Date(Number(process.env.SOURCE_DATE_EPOCH) * 1000)
    : new Date(Math.floor(newestInputMtime / 1000) * 1000);
  if (Number.isNaN(mtime.getTime())) throw new Error('SOURCE_DATE_EPOCH is not a valid Unix timestamp.');

  // manifest.json first so the archive opens straight into the extension.
  const ordered = [
    ...verified.files.filter((file) => file.path === 'manifest.json'),
    ...verified.files.filter((file) => file.path !== 'manifest.json'),
  ];
  const inputs = {};
  const expected = new Map();
  for (const file of ordered) {
    const data = readFileSync(path.join(DIST, file.path));
    expected.set(file.path, data);
    inputs[file.path] = [new Uint8Array(data), { level: 9, mtime }];
  }

  const zipBytes = zipSync(inputs, { level: 9, mtime });

  mkdirSync(RELEASE_DIR, { recursive: true });
  const zipName = `tabpilot-v${version}-chrome.zip`;
  const zipPath = path.join(RELEASE_DIR, zipName);
  writeFileSync(zipPath, zipBytes);

  // ---- Independent verification of the written ZIP ------------------------
  const readBack = readFileSync(zipPath);
  const unzipped = unzipSync(new Uint8Array(readBack));
  const actualNames = Object.keys(unzipped).sort();
  const expectedNames = [...expected.keys()].sort();

  const problems = [];
  if (JSON.stringify(actualNames) !== JSON.stringify(expectedNames)) {
    problems.push(
      `ZIP entries differ from dist/: expected ${expectedNames.length} entries, found ${actualNames.length}.`,
    );
  }
  for (const name of expectedNames) {
    if (name.startsWith('/') || name.includes('\\') || name.split('/').includes('..')) {
      problems.push(`Unsafe ZIP entry path: ${name}`);
      continue;
    }
    const entry = unzipped[name];
    if (!entry) {
      problems.push(`Missing ZIP entry: ${name}`);
      continue;
    }
    if (!Buffer.from(entry).equals(expected.get(name))) {
      problems.push(`ZIP entry does not match dist/ byte-for-byte: ${name}`);
    }
  }
  if (!actualNames.includes('manifest.json')) problems.push('ZIP does not have manifest.json at its root.');
  if (actualNames.some((name) => name.endsWith('.map'))) problems.push('ZIP contains source maps.');
  if (actualNames.some((name) => name.includes('/dist/') || name.startsWith('dist/'))) {
    problems.push('ZIP contains a nested dist/ folder.');
  }
  if (unzipped['manifest.json']) {
    let zippedManifest = null;
    try {
      zippedManifest = JSON.parse(strFromU8(unzipped['manifest.json']));
    } catch {
      problems.push('ZIP manifest.json is not valid JSON.');
    }
    if (zippedManifest && zippedManifest.version !== version) {
      problems.push(
        `ZIP manifest version "${String(zippedManifest.version)}" does not match package.json "${version}".`,
      );
    }
  }
  if (problems.length > 0) {
    rmSync(zipPath, { force: true });
    throw new Error(`ZIP verification failed; removed ${zipName}:\n- ${problems.join('\n- ')}`);
  }

  const sha256 = createHash('sha256').update(readBack).digest('hex');
  const sumsName = 'SHA256SUMS.txt';
  const sumsPath = path.join(RELEASE_DIR, sumsName);
  writeFileSync(sumsPath, `${sha256}  ${zipName}\n`);

  console.log(`✓ Packaged TabPilot ${version}`);
  console.log(`  archive:  release/${zipName} (${KB(readBack.length)}, ${actualNames.length} entries)`);
  console.log(`  sha256:   ${sha256}`);
  console.log(`  checksum: release/${sumsName}`);
  console.log(
    `  verified: entries match dist/ byte-for-byte; manifest.json at ZIP root; version ${version}; no maps/source files`,
  );
  for (const name of actualNames) {
    console.log(`    ${name.padEnd(42)} ${String(unzipped[name].length).padStart(8)} B`);
  }
} catch (error) {
  console.error(`✗ ${error instanceof Error ? error.message : String(error)}`);
  process.exit(1);
}
