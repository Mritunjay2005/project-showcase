#!/usr/bin/env node
/**
 * Verifies that dist/ is a complete, self-contained, MV3-compliant production
 * build whose manifest version matches package.json.
 *
 * Run: npm run check:dist   (after npm run build)
 */
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { verifyDist } from './lib/dist-check.mjs';
import { readPackageVersion } from './lib/version.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const DIST = path.join(ROOT, 'dist');
const KB = (bytes) => `${(bytes / 1024).toFixed(2)} KB`;

try {
  const version = readPackageVersion(ROOT);
  const result = verifyDist({ distDir: DIST, expectedVersion: version });
  console.log(`✓ dist/ verified for TabPilot ${result.version}`);
  console.log(
    `  ${result.files.length} files, ${KB(result.totalBytes)} total; MV3; minimum Chrome ${result.manifest.minimum_chrome_version}`,
  );
  console.log(`  permissions: ${result.manifest.permissions.join(', ')}; explicit CSP; no remote code or network APIs`);
  for (const file of result.files) {
    console.log(`    ${file.path.padEnd(42)} ${String(file.bytes).padStart(8)} B`);
  }
} catch (error) {
  console.error(`✗ ${error instanceof Error ? error.message : String(error)}`);
  process.exit(1);
}
