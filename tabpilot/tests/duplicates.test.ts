import { describe, expect, it } from 'vitest';
import type { TabSnapshot } from '../src/core/models';
import { groupDuplicates, totalRemovable } from '../src/core/duplicates';

function tab(overrides: Partial<TabSnapshot> & { tabId: number; url: string }): TabSnapshot {
  return {
    windowId: 1,
    index: overrides.tabId,
    title: overrides.url,
    pinned: false,
    active: false,
    ...overrides,
  };
}

const base = { ignorePinned: true, stripTracking: true };

describe('groupDuplicates', () => {
  it('returns nothing when every URL is unique', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://a.test/' }),
      tab({ tabId: 2, url: 'https://b.test/' }),
    ];
    expect(groupDuplicates(tabs, base)).toEqual([]);
    expect(totalRemovable([])).toBe(0);
  });

  it('groups URLs that normalize to the same page', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://shop.test/item?id=1&utm_source=email', index: 0 }),
      tab({ tabId: 2, url: 'https://shop.test/item/?id=1', index: 1 }),
      tab({ tabId: 3, url: 'https://other.test/', index: 2 }),
    ];
    const groups = groupDuplicates(tabs, base);
    expect(groups).toHaveLength(1);
    expect(groups[0]!.tabs.map((t) => t.tabId)).toEqual([1, 2]);
    expect(groups[0]!.survivorTabId).toBe(1);
    expect(groups[0]!.removableTabIds).toEqual([2]);
    expect(groups[0]!.displayUrl).toBe('https://shop.test/item?id=1&utm_source=email');
  });

  it('keeps the active tab even if it is not the first', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://a.test/', index: 0 }),
      tab({ tabId: 2, url: 'https://a.test/', index: 1, active: true }),
      tab({ tabId: 3, url: 'https://a.test/', index: 2 }),
    ];
    const [group] = groupDuplicates(tabs, base);
    expect(group!.survivorTabId).toBe(2);
    expect(group!.removableTabIds).toEqual([1, 3]);
  });

  it('prefers a pinned tab as survivor when none is active', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://a.test/', index: 0 }),
      tab({ tabId: 2, url: 'https://a.test/', index: 1, pinned: true }),
    ];
    const [group] = groupDuplicates(tabs, base);
    expect(group!.survivorTabId).toBe(2);
    expect(group!.removableTabIds).toEqual([1]);
  });

  it('excludes pinned tabs from removal when ignorePinned is on', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://a.test/', index: 0 }),
      tab({ tabId: 2, url: 'https://a.test/', index: 1 }),
      tab({ tabId: 3, url: 'https://a.test/', index: 2, pinned: true }),
      tab({ tabId: 4, url: 'https://a.test/', index: 3, pinned: true }),
    ];
    const [group] = groupDuplicates(tabs, base);
    // The first pinned tab survives; unpinned duplicates close, other pinned stay.
    expect(group!.survivorTabId).toBe(3);
    expect(group!.removableTabIds).toEqual([1, 2]);
  });

  it('includes pinned duplicates when ignorePinned is off', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://a.test/', index: 0 }),
      tab({ tabId: 2, url: 'https://a.test/', index: 1, pinned: true }),
    ];
    const [group] = groupDuplicates(tabs, { ...base, ignorePinned: false });
    // Without protection the left-most tab wins, so the pinned duplicate is closable.
    expect(group!.survivorTabId).toBe(1);
    expect(group!.removableTabIds).toEqual([2]);
  });

  it('skips a group entirely when every duplicate is pinned and pinned are ignored', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://a.test/', index: 0, pinned: true, active: true }),
      tab({ tabId: 2, url: 'https://a.test/', index: 1, pinned: true }),
    ];
    expect(groupDuplicates(tabs, base)).toEqual([]);
  });

  it('detects duplicates across different windows', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://a.test/', index: 0, windowId: 1 }),
      tab({ tabId: 2, url: 'https://a.test/', index: 0, windowId: 2 }),
    ];
    const groups = groupDuplicates(tabs, base);
    expect(groups).toHaveLength(1);
    expect(groups[0]!.removableTabIds).toEqual([2]);
  });

  it('ignores non-web tabs', () => {
    const tabs = [
      tab({ tabId: 1, url: 'chrome://newtab/' }),
      tab({ tabId: 2, url: 'chrome://newtab/' }),
      tab({ tabId: 3, url: 'not a url' }),
    ];
    expect(groupDuplicates(tabs, base)).toEqual([]);
  });

  it('sorts groups by how many tabs can be closed', () => {
    const tabs = [
      tab({ tabId: 1, url: 'https://one.test/', index: 0 }),
      tab({ tabId: 2, url: 'https://one.test/', index: 1 }),
      tab({ tabId: 3, url: 'https://two.test/', index: 2 }),
      tab({ tabId: 4, url: 'https://two.test/', index: 3 }),
      tab({ tabId: 5, url: 'https://two.test/', index: 4 }),
    ];
    const groups = groupDuplicates(tabs, base);
    expect(groups.map((g) => g.displayUrl)).toEqual([
      'https://two.test/',
      'https://one.test/',
    ]);
    expect(totalRemovable(groups)).toBe(3);
  });

  it('keeps tabs in a group sorted by on-screen index', () => {
    const tabs = [
      tab({ tabId: 9, url: 'https://a.test/', index: 5 }),
      tab({ tabId: 4, url: 'https://a.test/', index: 2 }),
    ];
    const [group] = groupDuplicates(tabs, base);
    expect(group!.tabs.map((t) => t.tabId)).toEqual([4, 9]);
    expect(group!.survivorTabId).toBe(4);
  });
});
