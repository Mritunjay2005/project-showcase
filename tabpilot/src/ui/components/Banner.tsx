import { cx } from '../lib/cx';
import { IconAlert, IconCheck, IconInfo, IconX } from './icons';

export type BannerKind = 'ok' | 'err' | 'info';

export interface BannerData {
  kind: BannerKind;
  text: string;
}

const STYLES: Record<BannerKind, string> = {
  ok: 'border-emerald-200 bg-emerald-50 text-emerald-800',
  err: 'border-rose-200 bg-rose-50 text-rose-800',
  info: 'border-sky-200 bg-sky-50 text-sky-800',
};

export function Banner({ banner, onDismiss }: { banner: BannerData; onDismiss?: () => void }) {
  const Icon = banner.kind === 'ok' ? IconCheck : banner.kind === 'err' ? IconAlert : IconInfo;
  return (
    <div
      role={banner.kind === 'err' ? 'alert' : 'status'}
      aria-live="polite"
      className={cx(
        'mx-3 mt-3 flex items-start gap-2 rounded-xl border px-3 py-2 text-[12px] leading-snug',
        STYLES[banner.kind],
      )}
    >
      <Icon className="mt-0.5 size-3.5 shrink-0" />
      <p className="min-w-0 flex-1 break-words">{banner.text}</p>
      {onDismiss && (
        <button
          type="button"
          onClick={onDismiss}
          aria-label="Dismiss message"
          className="-mr-0.5 shrink-0 rounded-md p-0.5 opacity-60 transition hover:bg-black/5 hover:opacity-100"
        >
          <IconX className="size-3.5" />
        </button>
      )}
    </div>
  );
}
