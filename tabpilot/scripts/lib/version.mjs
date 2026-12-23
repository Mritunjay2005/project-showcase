import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';

/**
 * Chrome manifest versions are 1–4 dot-separated integers (0–65535 each, no
 * leading zeros). This is stricter than semver, so package.json is validated
 * before it is ever written into dist/manifest.json.
 */
const MAX_SEGMENTS = 4;
const MAX_COMPONENT = 65535;

export function parseChromeVersion(raw) {
  if (typeof raw !== 'string' || raw.length === 0) {
    throw new Error('Version must be a non-empty string.');
  }
  const parts = raw.split('.');
  if (parts.length < 1 || parts.length > MAX_SEGMENTS) {
    throw new Error(
      `Invalid Chrome extension version "${raw}": expected 1–${MAX_SEGMENTS} dot-separated integers.`,
    );
  }
  for (const part of parts) {
    if (!/^(0|[1-9]\d*)$/.test(part)) {
      throw new Error(
        `Invalid Chrome extension version "${raw}": "${part}" is not a non-negative integer without leading zeros.`,
      );
    }
    if (Number(part) > MAX_COMPONENT) {
      throw new Error(
        `Invalid Chrome extension version "${raw}": each component must be <= ${MAX_COMPONENT}.`,
      );
    }
  }
  if (parts.every((part) => Number(part) === 0)) {
    throw new Error(`Invalid Chrome extension version "${raw}": version must be greater than 0.`);
  }
  return raw;
}

/** Reads and validates the version in package.json (the single source of truth). */
export function readPackageVersion(root) {
  const pkg = JSON.parse(readFileSync(join(root, 'package.json'), 'utf8'));
  return parseChromeVersion(pkg.version);
}

/**
 * Bumps package.json and package-lock.json together.
 * targets: "patch" | "minor" | "major" | an explicit Chrome-compatible version.
 */
export function bumpVersion(root, target) {
  const pkgPath = join(root, 'package.json');
  const lockPath = join(root, 'package-lock.json');
  const pkg = JSON.parse(readFileSync(pkgPath, 'utf8'));
  const current = parseChromeVersion(pkg.version);

  let next;
  if (target === 'patch' || target === 'minor' || target === 'major') {
    const [major, minor, patch] = current.split('.').map(Number);
    const core = [major ?? 0, minor ?? 0, patch ?? 0];
    if (target === 'major') next = `${core[0] + 1}.0.0`;
    else if (target === 'minor') next = `${core[0]}.${core[1] + 1}.0`;
    else next = `${core[0]}.${core[1]}.${core[2] + 1}`;
  } else {
    next = parseChromeVersion(target);
  }

  if (next === current) {
    throw new Error(`Version is already ${current}.`);
  }

  pkg.version = next;
  writeFileSync(pkgPath, `${JSON.stringify(pkg, null, 2)}\n`);

  const lock = JSON.parse(readFileSync(lockPath, 'utf8'));
  lock.version = next;
  if (lock.packages?.['']) lock.packages[''].version = next;
  writeFileSync(lockPath, `${JSON.stringify(lock, null, 2)}\n`);

  return { previous: current, next };
}

/** Verifies package.json, package-lock.json and the source manifest agree on shape. */
export function checkVersions(root) {
  const pkg = JSON.parse(readFileSync(join(root, 'package.json'), 'utf8'));
  const version = parseChromeVersion(pkg.version);

  const lock = JSON.parse(readFileSync(join(root, 'package-lock.json'), 'utf8'));
  const lockRoot = lock.packages?.['']?.version;
  if (lock.version !== version || lockRoot !== version) {
    throw new Error(
      `package-lock.json is out of sync with package.json (${version}): ` +
        `lock.version=${String(lock.version)}, lock.packages[""].version=${String(lockRoot)}. ` +
        'Run "npm install" or "npm run version:bump -- <patch|minor|major|x.y.z>".',
    );
  }

  const manifest = JSON.parse(readFileSync(join(root, 'public', 'manifest.json'), 'utf8'));
  if (manifest.version !== '0.0.0') {
    throw new Error(
      `public/manifest.json version must stay the build placeholder "0.0.0" (found "${manifest.version}"); ` +
        'the real version is injected from package.json at build time.',
    );
  }

  return version;
}
