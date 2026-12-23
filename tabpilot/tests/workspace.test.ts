import { describe, expect, it } from 'vitest';
import {
  createWorkspace,
  isWorkspace,
  isWorkspaceId,
  isWorkspaceSummary,
  sanitizeName,
  toSummary,
  toWorkspaceTabs,
  truncate,
} from '../src/core/workspace';

describe('sanitizeName', () => {
  it('trims and collapses whitespace', () => {
    expect(sanitizeName('  Research\t\tnotes   Q4  ')).toBe('Research notes Q4');
  });

  it('strips control characters', () => {
    expect(sanitizeName('a\u0000b\u001fc')).toBe('a b c');
  });

  it('caps the length by code points and keeps emoji intact', () => {
    const name = '🚀'.repeat(80);
    const clean = sanitizeName(name);
    expect(Array.from(clean)).toHaveLength(60);
    expect(clean.endsWith('…')).toBe(true);
    expect(clean).not.toContain('\uFFFD');
  });

  it('returns an empty string for blank input', () => {
    expect(sanitizeName('   \n\t ')).toBe('');
  });
});

describe('truncate', () => {
  it('leaves short strings alone', () => {
    expect(truncate('hello', 10)).toBe('hello');
  });

  it('adds an ellipsis within the limit', () => {
    expect(truncate('abcdef', 4)).toBe('abc…');
    expect(Array.from(truncate('😀😀😀😀', 3))).toHaveLength(3);
  });
});

describe('createWorkspace', () => {
  const tabs = [{ url: 'https://a.test/', title: 'A', pinned: false }];

  it('builds a valid workspace', () => {
    const ws = createWorkspace('  My tabs  ', tabs, 1234);
    expect(ws.name).toBe('My tabs');
    expect(ws.createdAt).toBe(1234);
    expect(ws.updatedAt).toBe(1234);
    expect(ws.tabCount).toBe(1);
    expect(ws.schemaVersion).toBe(1);
    expect(isWorkspace(ws)).toBe(true);
    expect(isWorkspace(toSummary(ws))).toBe(false);
  });

  it('rejects blank names', () => {
    expect(() => createWorkspace('   ', tabs)).toThrowError(/name/i);
  });

  it('rejects empty tab lists', () => {
    expect(() => createWorkspace('Empty', [])).toThrowError(/no saveable/i);
  });

  it('rejects more tabs than the cap', () => {
    const many = Array.from({ length: 501 }, (_, i) => ({
      url: `https://a.test/${i}`,
      title: 'x',
      pinned: false,
    }));
    expect(() => createWorkspace('Too many', many)).toThrowError(/at most/i);
  });
});

describe('workspace id and shape guards', () => {
  const id = '00000000-0000-4000-8000-000000000000';
  const summary = { id, name: 'S', createdAt: 1, updatedAt: 2, tabCount: 1 };

  it('accepts only canonical UUIDs as ids', () => {
    expect(isWorkspaceId(id)).toBe(true);
    expect(isWorkspaceId(id.toUpperCase())).toBe(true);
    for (const bad of ['index', 'ws:index', 'meta', '', '1', `${id}x`, ` ${id}`, '../x', null, 7]) {
      expect(isWorkspaceId(bad), String(bad)).toBe(false);
    }
  });

  it('rejects summaries with reserved-key ids or non-finite data', () => {
    expect(isWorkspaceSummary(summary)).toBe(true);
    expect(isWorkspaceSummary({ ...summary, id: 'index' })).toBe(false);
    expect(isWorkspaceSummary({ ...summary, id: 'ws:index' })).toBe(false);
    expect(isWorkspaceSummary({ ...summary, createdAt: Infinity })).toBe(false);
    expect(isWorkspaceSummary({ ...summary, updatedAt: Number.NaN })).toBe(false);
    expect(isWorkspaceSummary({ ...summary, tabCount: -1 })).toBe(false);
    expect(isWorkspaceSummary({ ...summary, tabCount: 1.5 })).toBe(false);
    expect(isWorkspaceSummary({ ...summary, name: 5 })).toBe(false);
    expect(isWorkspaceSummary(null)).toBe(false);
  });

  it('rejects workspace bodies whose id is not a UUID or whose tabs are malformed', () => {
    const valid = { ...summary, schemaVersion: 1, tabs: [{ url: 'https://a.test/', title: 'A', pinned: false }] };
    expect(isWorkspace(valid)).toBe(true);
    expect(isWorkspace({ ...valid, id: 'index' })).toBe(false);
    expect(isWorkspace({ ...valid, tabs: [{ url: 'https://a.test/', title: 'A' }] })).toBe(false);
    expect(isWorkspace({ ...valid, tabs: [null] })).toBe(false);
    expect(isWorkspace({ ...valid, tabs: 'nope' })).toBe(false);
  });
});

describe('toWorkspaceTabs', () => {
  it('skips restricted pages and counts them', () => {
    const { tabs, skipped } = toWorkspaceTabs([
      { url: 'https://a.test/', title: 'A', pinned: false },
      { url: 'chrome://extensions/', title: 'Extensions', pinned: false },
      { url: 'chrome://settings/', title: 'Settings', pinned: false },
      { url: 'https://b.test/', title: 'B', pinned: true },
    ]);
    expect(tabs).toEqual([
      { url: 'https://a.test/', title: 'A', pinned: false },
      { url: 'https://b.test/', title: 'B', pinned: true },
    ]);
    expect(skipped).toBe(2);
  });

  it('falls back to the URL when a title is missing', () => {
    const { tabs } = toWorkspaceTabs([{ url: 'https://a.test/x', title: '', pinned: false }]);
    expect(tabs[0]!.title).toBe('https://a.test/x');
  });
});
