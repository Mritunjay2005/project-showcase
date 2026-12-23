import { MAX_URL_LENGTH } from '../shared/constants';

const TRACKING_PARAMS = new Set([
  'gclid',
  'fbclid',
  'msclkid',
  'igshid',
  'mc_cid',
  'mc_eid',
  'yclid',
  'twclid',
  'ref_src',
  'ref_url',
  'spm',
  'si',
]);

const TRACKING_PREFIXES = ['utm_', 'pk_', 'mtm_', '_hs'];

function isTrackingParam(name: string): boolean {
  const key = name.toLowerCase();
  if (TRACKING_PARAMS.has(key)) return true;
  return TRACKING_PREFIXES.some((prefix) => key.startsWith(prefix));
}

/**
 * Whether a URL can be saved and reopened by the extension.
 * Only http(s) — chrome://, chrome-extension://, file://, about:, data: etc.
 * are either privileged or unreadable without extra permissions.
 */
export function isRestorableUrl(rawUrl: string): boolean {
  if (!rawUrl || rawUrl.length > MAX_URL_LENGTH) return false;
  try {
    const url = new URL(rawUrl);
    return url.protocol === 'http:' || url.protocol === 'https:';
  } catch {
    return false;
  }
}

/**
 * Produces the key used to decide whether two tabs point at "the same page".
 * Returns null for anything we must never dedupe.
 *
 * Deliberate choices:
 *  - `www.` is NOT stripped (it can be a genuinely different host).
 *  - http and https are NOT merged (different security context).
 *  - tracking parameters are dropped, remaining params are sorted.
 *  - the fragment is kept only for hash-routed apps (#/route, #!/route).
 */
export function dedupeKey(rawUrl: string, options?: { stripTracking?: boolean }): string | null {
  const stripTracking = options?.stripTracking ?? true;
  let url: URL;
  try {
    url = new URL(rawUrl);
  } catch {
    return null;
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') return null;

  const host = url.hostname.toLowerCase();
  const port = url.port ? `:${url.port}` : '';

  let path = url.pathname || '/';
  if (path.length > 1) {
    path = path.replace(/\/+$/, '') || '/';
  }

  let params = [...url.searchParams.entries()];
  if (stripTracking) {
    params = params.filter(([key]) => !isTrackingParam(key));
  }
  params.sort((a, b) => (a[0] === b[0] ? (a[1] < b[1] ? -1 : a[1] > b[1] ? 1 : 0) : a[0] < b[0] ? -1 : 1));
  const search = params.length
    ? `?${params.map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`).join('&')}`
    : '';

  const hash = /^#[/!]/.test(url.hash) ? url.hash : '';

  return `${url.protocol}//${host}${port}${path}${search}${hash}`;
}

/** Human-friendly host, e.g. "github.com". Falls back to the raw string. */
export function hostOf(rawUrl: string): string {
  try {
    const url = new URL(rawUrl);
    return url.hostname.replace(/^www\./, '');
  } catch {
    return rawUrl;
  }
}

/** Path + query, used as a secondary line in the UI. */
export function pathOf(rawUrl: string): string {
  try {
    const url = new URL(rawUrl);
    const value = `${url.pathname}${url.search}`;
    return value === '/' ? '' : value;
  } catch {
    return '';
  }
}
