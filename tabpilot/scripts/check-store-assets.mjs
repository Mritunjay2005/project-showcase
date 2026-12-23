#!/usr/bin/env node
/**
 * Verifies that the committed Chrome Web Store listing assets exist and have
 * the exact dimensions required by the store.
 *
 * Run: npm run check:store
 */
import { existsSync, readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { pngDimensions } from './lib/dist-check.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const STORE = path.join(ROOT, 'store');

const EXPECTED = [
  ['icon-128.png', 128, 128, 'Store icon'],
  ['screenshot-1-workspaces.png', 1280, 800, 'Screenshot 1 — Workspaces'],
  ['screenshot-2-duplicates.png', 1280, 800, 'Screenshot 2 — Duplicate tabs'],
  ['screenshot-3-settings.png', 1280, 800, 'Screenshot 3 — Settings & privacy'],
  ['promo-small-440x280.png', 440, 280, 'Small promo tile'],
  ['promo-marquee-1400x560.png', 1400, 560, 'Marquee promo tile'],
];

try {
  const problems = [];
  for (const [name, width, height, label] of EXPECTED) {
    const file = path.join(STORE, name);
    if (!existsSync(file)) {
      problems.push(`Missing store asset: store/${name} (${label}). Run "npm run store:assets".`);
      continue;
    }
    const buffer = readFileSync(file);
    const dims = pngDimensions(buffer);
    if (!dims) {
      problems.push(`store/${name} is not a valid PNG.`);
    } else if (dims.width !== width || dims.height !== height) {
      problems.push(
        `store/${name} must be ${width}x${height} (found ${dims.width}x${dims.height}).`,
      );
    } else if (buffer.length < (name === 'icon-128.png' ? 500 : 10 * 1024)) {
      problems.push(`store/${name} is suspiciously small (${buffer.length} bytes).`);
    }
  }
  if (problems.length > 0) throw new Error(problems.join('\n- '));
  console.log(`✓ store/ assets verified (${EXPECTED.length} files: 1 icon, 3 screenshots, 2 promo tiles)`);
  for (const [name, width, height] of EXPECTED) {
    console.log(`    ${name.padEnd(32)} ${width}x${height}`);
  }
} catch (error) {
  console.error(`✗ ${error instanceof Error ? error.message : String(error)}`);
  process.exit(1);
}
