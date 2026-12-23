#!/usr/bin/env node
/**
 * Extracts the release-notes section for a version from CHANGELOG.md.
 *
 * Usage:
 *   node scripts/release-notes.mjs                  # print notes for package.json version
 *   node scripts/release-notes.mjs --output release/RELEASE_NOTES.md
 *   node scripts/release-notes.mjs 1.0.0
 */
import { mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { readPackageVersion } from './lib/version.mjs';

const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

const escapeRegExp = (value) => value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

export function extractReleaseNotes(changelog, version) {
  const lines = changelog.split(/\r?\n/);
  const heading = new RegExp(`^##\\s+\\[?v?${escapeRegExp(version)}\\]?(?:\\s+-\\s+.*)?\\s*$`);
  const start = lines.findIndex((line) => heading.test(line));
  if (start === -1) return null;
  let end = lines.length;
  for (let index = start + 1; index < lines.length; index += 1) {
    if (/^##\s+/.test(lines[index])) {
      end = index;
      break;
    }
  }
  const body = lines.slice(start + 1, end).join('\n').trim();
  return body.length > 0 ? body : null;
}

function main() {
  const args = process.argv.slice(2);
  let version;
  let output;
  for (let index = 0; index < args.length; index += 1) {
    const arg = args[index];
    if (arg === '--output' || arg === '-o') {
      output = args[index + 1];
      index += 1;
      if (!output) throw new Error(`${arg} requires a file path.`);
    } else if (arg.startsWith('-')) {
      throw new Error(`Unknown option: ${arg}`);
    } else if (!version) {
      version = arg;
    } else {
      throw new Error(`Unexpected argument: ${arg}`);
    }
  }

  const resolvedVersion = version ?? readPackageVersion(ROOT);
  const changelogPath = path.join(ROOT, 'CHANGELOG.md');
  const notes = extractReleaseNotes(readFileSync(changelogPath, 'utf8'), resolvedVersion);
  if (!notes) {
    throw new Error(
      `No "## [${resolvedVersion}]" section with content found in CHANGELOG.md. Add release notes before releasing.`,
    );
  }

  const text = `${notes}\n`;
  if (output) {
    const outputPath = path.resolve(ROOT, output);
    mkdirSync(path.dirname(outputPath), { recursive: true });
    writeFileSync(outputPath, text);
    console.log(`Wrote release notes for ${resolvedVersion} to ${path.relative(ROOT, outputPath)}`);
  } else {
    process.stdout.write(text);
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  try {
    main();
  } catch (error) {
    console.error(`error: ${error instanceof Error ? error.message : String(error)}`);
    process.exit(1);
  }
}
