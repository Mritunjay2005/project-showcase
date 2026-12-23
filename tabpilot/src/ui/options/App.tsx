import { useRef, useState, type ChangeEvent, type ReactNode } from 'react';
import type { ExportPayload, Meta, Settings, Stats } from '../../core/models';
import { send } from '../../platform/messaging';
import { getMeta } from '../../platform/storage';
import { Banner, type BannerData } from '../components/Banner';
import { Button } from '../components/Button';
import { ConfirmDialog } from '../components/ConfirmDialog';
import { Spinner } from '../components/Spinner';
import { Toggle } from '../components/Toggle';
import {
  IconDownload,
  IconTrash,
  IconUpload,
  Logo,
} from '../components/icons';
import { useStoredState } from '../hooks/useStoredState';
import { formatBytes, plural } from '../lib/format';

const QUOTA_BYTES = 10 * 1024 * 1024;

async function loadStats(): Promise<Stats> {
  const result = await send<Stats>({ type: 'data/stats' });
  if (!result.ok) throw new Error(result.error.message);
  return result.data;
}

interface PendingImport {
  filename: string;
  json: string;
}

export function App() {
  const meta = useStoredState<Meta>(() => getMeta(), []);
  const stats = useStoredState<Stats>(() => loadStats(), []);

  const [banner, setBanner] = useState<BannerData | null>(null);
  const [busy, setBusy] = useState<string | null>(null);
  const [pendingImport, setPendingImport] = useState<PendingImport | null>(null);
  const [confirmClear, setConfirmClear] = useState(false);
  const fileInput = useRef<HTMLInputElement>(null);

  const settings = meta.data?.settings;

  const updateSetting = async (patch: Partial<Settings>) => {
    const result = await send<Meta>({ type: 'settings/update', patch });
    if (!result.ok) {
      setBanner({ kind: 'err', text: result.error.message });
      return;
    }
    await meta.reload();
    setBanner({ kind: 'ok', text: 'Setting saved.' });
  };

  const handleExport = async () => {
    setBusy('export');
    const result = await send<ExportPayload>({ type: 'data/export' });
    setBusy(null);
    if (!result.ok) {
      setBanner({ kind: 'err', text: result.error.message });
      return;
    }

    const blob = new Blob([result.data.json], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = result.data.filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);

    setBanner({
      kind: 'ok',
      text: `Exported ${plural(stats.data?.workspaceCount ?? 0, 'workspace')} to ${result.data.filename}.`,
    });
  };

  const onFilePicked = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file) return;

    if (file.size > 5 * 1024 * 1024) {
      setBanner({ kind: 'err', text: 'That file is larger than the 5 MB import limit.' });
      return;
    }
    try {
      const json = await file.text();
      setPendingImport({ filename: file.name, json });
    } catch {
      setBanner({ kind: 'err', text: 'Could not read that file.' });
    }
  };

  const confirmImport = async () => {
    if (!pendingImport) return;
    setBusy('import');
    const result = await send<{ imported: number }>({ type: 'data/import', json: pendingImport.json });
    setBusy(null);
    setPendingImport(null);
    if (!result.ok) {
      setBanner({ kind: 'err', text: result.error.message });
      return;
    }
    await Promise.all([meta.reload(), stats.reload()]);
    setBanner({
      kind: 'ok',
      text: `Imported ${plural(result.data.imported, 'workspace')}. Your previous workspaces were replaced.`,
    });
  };

  const clearAllData = async () => {
    setBusy('clear');
    const result = await send<{ cleared: true }>({ type: 'data/clear' });
    setBusy(null);
    setConfirmClear(false);
    if (!result.ok) {
      setBanner({ kind: 'err', text: result.error.message });
      return;
    }
    await Promise.all([meta.reload(), stats.reload()]);
    setBanner({ kind: 'ok', text: 'All saved workspaces and settings were deleted.' });
  };

  const usedBytes = stats.data?.bytes ?? 0;
  const usedPercent = Math.min(100, Math.round((usedBytes / QUOTA_BYTES) * 100));

  return (
    <div className="min-h-screen bg-slate-50">
      <header className="border-b border-slate-200 bg-white">
        <div className="mx-auto flex max-w-2xl items-center gap-3 px-6 py-4">
          <Logo className="size-9" />
          <div>
            <h1 className="text-[15px] font-semibold tracking-tight text-slate-900">
              TabPilot settings
            </h1>
            <p className="text-[12px] text-slate-500">
              Workspaces live in this browser profile only. No accounts, no network requests.
            </p>
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-2xl space-y-4 px-6 py-6">
        {banner && <Banner banner={banner} onDismiss={() => setBanner(null)} />}

        <Card
          title="Behaviour"
          description="These apply to saving, restoring and duplicate detection."
        >
          {!settings ? (
            <LoadingRow />
          ) : (
            <div className="divide-y divide-slate-100">
              <Toggle
                label="Show duplicate count on the toolbar badge"
                description="The badge shows how many redundant tabs are currently open across all windows."
                checked={settings.badgeEnabled}
                onChange={(next) => void updateSetting({ badgeEnabled: next })}
              />
              <Toggle
                label="Lazy restore for large workspaces"
                description="Restored tabs beyond the first few are unloaded until you click them. Keeps memory flat for big sessions."
                checked={settings.lazyRestore}
                onChange={(next) => void updateSetting({ lazyRestore: next })}
              />
              <Toggle
                label="Never close pinned duplicates"
                description="Pinned tabs still count as duplicates, but they are never preselected for closing."
                checked={settings.ignorePinnedInDedupe}
                onChange={(next) => void updateSetting({ ignorePinnedInDedupe: next })}
              />
            </div>
          )}
        </Card>

        <Card title="Local storage" description="Everything is stored with chrome.storage.local.">
          {stats.loading && !stats.data ? (
            <LoadingRow />
          ) : stats.error ? (
            <p className="text-[12.5px] text-rose-600">{stats.error}</p>
          ) : (
            <div className="space-y-3">
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <p className="text-[13px] font-medium text-slate-800">
                  {formatBytes(usedBytes)}{' '}
                  <span className="font-normal text-slate-500">of {formatBytes(QUOTA_BYTES)} used</span>
                </p>
                <p className="text-[12px] text-slate-500">
                  {plural(stats.data?.workspaceCount ?? 0, 'workspace')} ·{' '}
                  {plural(stats.data?.tabCount ?? 0, 'saved tab')}
                </p>
              </div>
              <div
                className="h-2 overflow-hidden rounded-full bg-slate-100"
                role="progressbar"
                aria-valuemin={0}
                aria-valuemax={100}
                aria-valuenow={usedPercent}
                aria-label="Storage used"
              >
                <div
                  className={
                    usedPercent > 80
                      ? 'h-full rounded-full bg-rose-500'
                      : usedPercent > 50
                        ? 'h-full rounded-full bg-amber-400'
                        : 'h-full rounded-full bg-indigo-500'
                  }
                  style={{ width: `${Math.max(usedPercent, usedBytes > 0 ? 1 : 0)}%` }}
                />
              </div>
              <p className="text-[12px] leading-relaxed text-slate-500">
                Up to 50 workspaces, 500 tabs each. At least 2 MB is kept free so saving never fails
                on a full quota.
              </p>
            </div>
          )}
        </Card>

        <Card
          title="Backup"
          description="Move your workspaces between browser profiles. Exported files are plain, unencrypted JSON — they contain your saved URLs, so keep them somewhere private."
        >
          <div className="flex flex-wrap gap-2">
            <Button
              variant="secondary"
              onClick={() => void handleExport()}
              disabled={busy !== null || (stats.data?.workspaceCount ?? 0) === 0}
            >
              {busy === 'export' ? <Spinner className="size-3.5" /> : <IconDownload className="size-4" />}
              Export workspaces
            </Button>
            <Button
              variant="secondary"
              onClick={() => fileInput.current?.click()}
              disabled={busy !== null}
            >
              {busy === 'import' ? <Spinner className="size-3.5" /> : <IconUpload className="size-4" />}
              Import from file…
            </Button>
            <input
              ref={fileInput}
              type="file"
              accept="application/json,.json"
              className="hidden"
              onChange={(event) => void onFilePicked(event)}
            />
          </div>
          {(stats.data?.workspaceCount ?? 0) === 0 && (
            <p className="mt-2 text-[12px] text-slate-400">Save a workspace first to export it.</p>
          )}
        </Card>

        <Card
          title="Delete everything"
          description="Removes every saved workspace and resets settings. Open tabs are not touched."
        >
          <Button variant="danger" onClick={() => setConfirmClear(true)} disabled={busy !== null}>
            <IconTrash className="size-4" /> Delete all TabPilot data
          </Button>
        </Card>

        <p className="pb-4 text-center text-[11.5px] text-slate-400">
          TabPilot never sends data anywhere. Permissions requested: storage (save workspaces) and
          tabs (read tab titles/URLs, open and close tabs).
        </p>
      </main>

      {pendingImport && (
        <ConfirmDialog
          title="Replace all saved workspaces?"
          body={`Importing “${pendingImport.filename}” replaces your current ${plural(stats.data?.workspaceCount ?? 0, 'workspace')}. Export a backup first if you are unsure.`}
          confirmLabel="Replace and import"
          busy={busy === 'import'}
          onConfirm={() => void confirmImport()}
          onCancel={() => setPendingImport(null)}
        />
      )}

      {confirmClear && (
        <ConfirmDialog
          title="Delete all TabPilot data?"
          body="Every saved workspace and setting on this device will be permanently removed. This cannot be undone."
          confirmLabel="Delete everything"
          busy={busy === 'clear'}
          onConfirm={() => void clearAllData()}
          onCancel={() => setConfirmClear(false)}
        />
      )}
    </div>
  );
}

function Card({
  title,
  description,
  children,
}: {
  title: string;
  description?: string;
  children: ReactNode;
}) {
  return (
    <section className="rounded-2xl border border-slate-200 bg-white p-5 shadow-sm">
      <h2 className="text-[13.5px] font-semibold text-slate-900">{title}</h2>
      {description && <p className="mt-1 mb-3 text-[12px] leading-relaxed text-slate-500">{description}</p>}
      <div className={description ? '' : 'mt-3'}>{children}</div>
    </section>
  );
}

function LoadingRow() {
  return (
    <p className="flex items-center gap-2 py-3 text-[12.5px] text-slate-400">
      <Spinner className="size-3.5" /> Loading…
    </p>
  );
}
