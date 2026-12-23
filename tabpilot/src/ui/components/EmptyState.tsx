import type { ReactNode } from 'react';

interface EmptyStateProps {
  icon: ReactNode;
  title: string;
  description: string;
  action?: ReactNode;
}

export function EmptyState({ icon, title, description, action }: EmptyStateProps) {
  return (
    <div className="flex flex-col items-center justify-center px-6 py-10 text-center">
      <div className="flex size-11 items-center justify-center rounded-2xl bg-indigo-50 text-indigo-500">
        {icon}
      </div>
      <h2 className="mt-3 text-[13.5px] font-semibold text-slate-800">{title}</h2>
      <p className="mt-1 max-w-[260px] text-[12px] leading-relaxed text-slate-500">{description}</p>
      {action && <div className="mt-3">{action}</div>}
    </div>
  );
}
