export function parseChromeVersion(raw: string): string;
export function readPackageVersion(root: string): string;
export function bumpVersion(
  root: string,
  target: 'patch' | 'minor' | 'major' | string,
): { previous: string; next: string };
export function checkVersions(root: string): string;
