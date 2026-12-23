import type { ErrorInfo } from './errors';
import type { RestoreMode, Settings } from '../core/models';

export type Result<T> = { ok: true; data: T } | { ok: false; error: ErrorInfo };

export type Request =
  | { type: 'workspace/save'; name: string; windowId: number }
  | { type: 'workspace/restore'; id: string; mode: RestoreMode; lazy: boolean; windowId: number }
  | { type: 'workspace/rename'; id: string; name: string }
  | { type: 'workspace/delete'; id: string }
  | { type: 'duplicates/scan' }
  | { type: 'duplicates/close'; tabIds: number[] }
  | { type: 'settings/update'; patch: Partial<Settings> }
  | { type: 'data/stats' }
  | { type: 'data/export' }
  | { type: 'data/import'; json: string }
  | { type: 'data/clear' };

export type RequestType = Request['type'];

const isInteger = (v: unknown): v is number => typeof v === 'number' && Number.isSafeInteger(v);
const isString = (v: unknown): v is string => typeof v === 'string';
const isBoolean = (v: unknown): v is boolean => typeof v === 'boolean';

/** Upper bound on a single close request; the extension never sends more. */
const MAX_CLOSE_IDS = 10_000;

/**
 * Validates and *reconstructs* an incoming message. Rebuilding the object
 * (rather than casting) means nothing unexpected rides along into handlers.
 */
export function parseRequest(value: unknown): Request | null {
  if (typeof value !== 'object' || value === null) return null;
  const m = value as Record<string, unknown>;

  switch (m.type) {
    case 'workspace/save':
      if (!isString(m.name) || !isInteger(m.windowId)) return null;
      return { type: 'workspace/save', name: m.name, windowId: m.windowId };

    case 'workspace/restore': {
      const mode = m.mode;
      if (!isString(m.id) || !isInteger(m.windowId)) return null;
      if (mode !== 'new-window' && mode !== 'current-window') return null;
      return {
        type: 'workspace/restore',
        id: m.id,
        mode,
        lazy: isBoolean(m.lazy) ? m.lazy : true,
        windowId: m.windowId,
      };
    }

    case 'workspace/rename':
      if (!isString(m.id) || !isString(m.name)) return null;
      return { type: 'workspace/rename', id: m.id, name: m.name };

    case 'workspace/delete':
      if (!isString(m.id)) return null;
      return { type: 'workspace/delete', id: m.id };

    case 'duplicates/scan':
      return { type: 'duplicates/scan' };

    case 'duplicates/close': {
      if (!Array.isArray(m.tabIds) || m.tabIds.length > MAX_CLOSE_IDS) return null;
      const tabIds = m.tabIds.filter(isInteger);
      if (tabIds.length !== m.tabIds.length) return null;
      return { type: 'duplicates/close', tabIds };
    }

    case 'settings/update': {
      if (typeof m.patch !== 'object' || m.patch === null) return null;
      const raw = m.patch as Record<string, unknown>;
      const patch: Partial<Settings> = {};
      if (isBoolean(raw.badgeEnabled)) patch.badgeEnabled = raw.badgeEnabled;
      if (isBoolean(raw.lazyRestore)) patch.lazyRestore = raw.lazyRestore;
      if (isBoolean(raw.ignorePinnedInDedupe)) patch.ignorePinnedInDedupe = raw.ignorePinnedInDedupe;
      return { type: 'settings/update', patch };
    }

    case 'data/stats':
      return { type: 'data/stats' };

    case 'data/export':
      return { type: 'data/export' };

    case 'data/import':
      if (!isString(m.json)) return null;
      return { type: 'data/import', json: m.json };

    case 'data/clear':
      return { type: 'data/clear' };

    default:
      return null;
  }
}
