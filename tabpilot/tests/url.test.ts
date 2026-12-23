import { describe, expect, it } from 'vitest';
import { dedupeKey, hostOf, isRestorableUrl, pathOf } from '../src/core/url';

describe('isRestorableUrl', () => {
  it('accepts http and https', () => {
    expect(isRestorableUrl('https://example.com')).toBe(true);
    expect(isRestorableUrl('http://example.com/a?b=1')).toBe(true);
  });

  it('rejects restricted and non-web schemes', () => {
    for (const url of [
      'chrome://extensions',
      'chrome-extension://abc/popup.html',
      'devtools://devtools/bundled/inspector.html',
      'file:///C:/secret.txt',
      'about:blank',
      'view-source:https://example.com',
      'javascript:alert(1)',
      'data:text/html,<h1>x</h1>',
      'edge://settings',
      'not a url',
      '',
    ]) {
      expect(isRestorableUrl(url), url).toBe(false);
    }
  });

  it('rejects absurdly long URLs', () => {
    expect(isRestorableUrl(`https://example.com/${'a'.repeat(3000)}`)).toBe(false);
  });
});

describe('dedupeKey', () => {
  it('normalizes trailing slashes and host casing', () => {
    expect(dedupeKey('https://Example.COM/path/')).toBe('https://example.com/path');
    expect(dedupeKey('https://example.com/')).toBe('https://example.com/');
  });

  it('strips default ports but keeps custom ones', () => {
    expect(dedupeKey('https://example.com:443/a')).toBe(dedupeKey('https://example.com/a'));
    expect(dedupeKey('http://example.com:80/a')).toBe(dedupeKey('http://example.com/a'));
    expect(dedupeKey('https://example.com:8443/a')).not.toBe(dedupeKey('https://example.com/a'));
  });

  it('drops tracking parameters and compares the rest regardless of order', () => {
    const a = dedupeKey('https://shop.test/item?utm_source=news&utm_medium=email&id=7&color=red');
    const b = dedupeKey('https://shop.test/item?color=red&id=7');
    expect(a).toBe(b);
    expect(a).toBe('https://shop.test/item?color=red&id=7');
  });

  it('keeps meaningful query parameters', () => {
    expect(dedupeKey('https://example.com/search?q=cats')).not.toBe(
      dedupeKey('https://example.com/search?q=dogs'),
    );
  });

  it('can be told to keep tracking parameters', () => {
    expect(dedupeKey('https://a.test/?utm_source=x', { stripTracking: false })).toBe(
      'https://a.test/?utm_source=x',
    );
  });

  it('drops plain anchors but keeps hash routes', () => {
    expect(dedupeKey('https://docs.test/guide#install')).toBe(dedupeKey('https://docs.test/guide'));
    expect(dedupeKey('https://app.test/#/inbox')).not.toBe(dedupeKey('https://app.test/#/settings'));
    expect(dedupeKey('https://app.test/#!/inbox')).not.toBe(dedupeKey('https://app.test/#!/settings'));
  });

  it('treats http and https as different pages', () => {
    expect(dedupeKey('http://example.com/')).not.toBe(dedupeKey('https://example.com/'));
  });

  it('does not strip www', () => {
    expect(dedupeKey('https://www.example.com/')).not.toBe(dedupeKey('https://example.com/'));
  });

  it('returns null for non-http(s) and invalid URLs', () => {
    expect(dedupeKey('chrome://newtab')).toBeNull();
    expect(dedupeKey('about:blank')).toBeNull();
    expect(dedupeKey('file:///C:/a.txt')).toBeNull();
    expect(dedupeKey('nonsense')).toBeNull();
  });
});

describe('display helpers', () => {
  it('extracts host and path safely', () => {
    expect(hostOf('https://www.github.com/acme/repo?tab=1')).toBe('github.com');
    expect(pathOf('https://github.com/acme/repo?tab=1')).toBe('/acme/repo?tab=1');
    expect(pathOf('https://github.com/')).toBe('');
    expect(hostOf('not a url')).toBe('not a url');
    expect(pathOf('not a url')).toBe('');
  });
});
