import { describe, expect, it } from 'vitest';
import { parseRequest } from '../src/shared/protocol';

const UUID = '00000000-0000-4000-8000-000000000000';

describe('parseRequest', () => {
  it('accepts well-formed requests and rebuilds them without extra fields', () => {
    const parsed = parseRequest({
      type: 'workspace/save',
      name: 'Work',
      windowId: 12,
      smuggled: 'ignored',
    });
    expect(parsed).toEqual({ type: 'workspace/save', name: 'Work', windowId: 12 });
    expect(parsed).not.toHaveProperty('smuggled');
  });

  it('defaults lazy to true when omitted on restore', () => {
    expect(parseRequest({ type: 'workspace/restore', id: UUID, mode: 'new-window', windowId: 1 })).toEqual({
      type: 'workspace/restore',
      id: UUID,
      mode: 'new-window',
      lazy: true,
      windowId: 1,
    });
  });

  it('rejects non-objects and unknown message types', () => {
    for (const value of [null, undefined, 'workspace/save', 42, [], {}, { type: 'evil/do-things' }]) {
      expect(parseRequest(value), JSON.stringify(value)).toBeNull();
    }
  });

  it('rejects non-integer window ids', () => {
    for (const windowId of [1.5, NaN, Infinity, '3', null]) {
      expect(parseRequest({ type: 'workspace/save', name: 'x', windowId })).toBeNull();
      expect(
        parseRequest({ type: 'workspace/restore', id: UUID, mode: 'current-window', windowId }),
      ).toBeNull();
    }
  });

  it('rejects invalid restore modes', () => {
    expect(
      parseRequest({ type: 'workspace/restore', id: UUID, mode: 'popup', windowId: 1 }),
    ).toBeNull();
  });

  it('rejects tab id lists that are not clean arrays of integers', () => {
    expect(parseRequest({ type: 'duplicates/close', tabIds: [1, 2.5] })).toBeNull();
    expect(parseRequest({ type: 'duplicates/close', tabIds: [1, '2'] })).toBeNull();
    expect(parseRequest({ type: 'duplicates/close', tabIds: [Number.MAX_SAFE_INTEGER + 1] })).toBeNull();
    expect(parseRequest({ type: 'duplicates/close', tabIds: 5 })).toBeNull();
    expect(parseRequest({ type: 'duplicates/close', tabIds: Array(10_001).fill(1) })).toBeNull();
    expect(parseRequest({ type: 'duplicates/close', tabIds: [3, 1, 3] })).toEqual({
      type: 'duplicates/close',
      tabIds: [3, 1, 3],
    });
  });

  it('keeps only known boolean settings from a patch', () => {
    expect(
      parseRequest({
        type: 'settings/update',
        patch: { badgeEnabled: false, lazyRestore: 'no', injected: true },
      }),
    ).toEqual({ type: 'settings/update', patch: { badgeEnabled: false } });
    expect(parseRequest({ type: 'settings/update', patch: null })).toBeNull();
  });

  it('validates string fields on import and rename', () => {
    expect(parseRequest({ type: 'data/import', json: 123 })).toBeNull();
    expect(parseRequest({ type: 'workspace/rename', id: UUID, name: null })).toBeNull();
    expect(parseRequest({ type: 'workspace/delete' })).toBeNull();
    expect(parseRequest({ type: 'data/import', json: '{}' })).toEqual({
      type: 'data/import',
      json: '{}',
    });
  });
});
