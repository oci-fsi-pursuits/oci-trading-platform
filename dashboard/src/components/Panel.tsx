interface PanelProps {
  title: string;
  children: React.ReactNode;
  className?: string;
}

export function Panel({ title, children, className = '' }: PanelProps) {
  return (
    <div className={`bg-[var(--color-bg-panel)] border border-[var(--color-border)] rounded-lg overflow-hidden ${className}`}>
      <div className="px-4 py-2 border-b border-[var(--color-border)] flex items-center justify-between">
        <h2 className="text-xs font-medium uppercase tracking-wider text-[var(--color-text-dim)]">
          {title}
        </h2>
      </div>
      <div className="p-4">
        {children}
      </div>
    </div>
  );
}
