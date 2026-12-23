#!/usr/bin/env node
/**
 * Version management for the Chrome extension manifest.
 *
 * Usage:
 *   node scripts/version.mjs check
 *   node scripts/version.mjs bump patch|minor|major|x.y.z
 *
 * package.json is the single source of truth. `vite build` injects its version
 * into dist/manifest.json, and Chrome Web Store versions must be 1–4 integer
 * components (no prerelease tags or leading zeros), so every bump is validated here.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { bumpVersion, checkVersions } from './lib/version.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const [command, ...args] = process.argv.slice(2);

function usage() {
  console.error('Usage: node scripts/version.mjs <check | bump patch|minor|major|x.y.z>');
}

try {
  if (command === 'check') {
    const version = checkVersions(ROOT);
    const pkg = JSON.parse(readFileSync(path.join(ROOT, 'package.json'), 'utf8'));
    console.log(`Version OK: ${version} (Chrome-compatible; package-lock and manifest placeholder in sync)`);
    console.log(`Name: ${pkg.name}`);
  } else if (command === 'bump') {
    const target = args[0];
    if (!target) {
      usage();
      process.exit(2);
    }
    const { previous, next } = bumpVersion(ROOT, target);
    console.log(`Bumped version: ${previous} -> ${next}`);
    console.log('Updated package.json and package-lock.json.');
    console.log('Next steps:');
    console.log('  1. Update CHANGELOG.md with the new version and date.');
    console.log('  2. Run "npm run release:prepare" to lint, test, build, verify and package.');
    console.log(`  3. Commit, tag v${next}, and push to trigger the GitHub Release workflow.`);
  } else {
    usage();
    process.exit(2);
  }
} catch (error) {
  console.error(`error: ${error instanceof Error ? error.message : String(error)}`);
  process.exit(1);
}
