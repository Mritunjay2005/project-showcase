import { toErrorInfo } from '../shared/errors';
import { parseRequest, type Request, type Result } from '../shared/protocol';
import { refreshBadge } from './badge';
import { handleClose, handleScan } from './handlers/duplicates';
import { handleClear, handleExport, handleImport, handleStats } from './handlers/data';
import { handleDelete, handleRename, handleRestore, handleSave } from './handlers/workspaces';
import { withLock } from './lock';
import { updateSettings } from '../platform/storage';

async function route(request: Request): Promise<unknown> {
  switch (request.type) {
    case 'workspace/save':
      return handleSave(request.name, request.windowId);
    case 'workspace/restore':
      return handleRestore(request.id, request.mode, request.lazy, request.windowId);
    case 'workspace/rename':
      return handleRename(request.id, request.name);
    case 'workspace/delete':
      return handleDelete(request.id);
    case 'duplicates/scan':
      return handleScan();
    case 'duplicates/close':
      return handleClose(request.tabIds);
    case 'settings/update': {
      // Read-modify-write on meta: must be serialized with other writes.
      const meta = await withLock(() => updateSettings(request.patch));
      // Badge visibility and pinned handling depend on settings, so refresh
      // right away instead of waiting for the next tab event.
      refreshBadge();
      return meta;
    }
    case 'data/stats':
      return handleStats();
    case 'data/export':
      return handleExport();
    case 'data/import':
      return handleImport(request.json);
    case 'data/clear':
      return handleClear();
    default: {
      const exhaustive: never = request;
      throw new Error(`Unhandled request: ${JSON.stringify(exhaustive)}`);
    }
  }
}

export async function handleRequest(message: unknown): Promise<Result<unknown>> {
  const request = parseRequest(message);
  if (!request) {
    return {
      ok: false,
      error: { code: 'INVALID_PAYLOAD', message: 'Unsupported request.' },
    };
  }
  try {
    return { ok: true, data: await route(request) };
  } catch (error) {
    return { ok: false, error: toErrorInfo(error) };
  }
}
