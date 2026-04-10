interface TopBarProps {
  connected: boolean;
  messageCount: number;
  symbol: string;
  onSymbolChange: (symbol: string) => void;
}

export function TopBar({ connected, messageCount, symbol, onSymbolChange }: TopBarProps) {
  return (
    <header className="h-12 border-b border-[var(--color-border)] bg-[var(--color-bg-panel)] flex items-center justify-between px-4">
      {/* Left: branding */}
      <div className="flex items-center gap-3">
        <span className="text-[var(--color-oracle-red)] font-bold text-sm tracking-wide">
          ORACLE
        </span>
        <span className="text-[var(--color-text-dim)] text-xs">|</span>
        <span className="text-[var(--color-text)] text-sm font-medium">
          Machu Picchu Exchange
        </span>
      </div>

      {/* Center: symbol selector */}
      <div className="flex items-center gap-2">
        {['BTC_USD', 'ETH_USD'].map(sym => (
          <button
            key={sym}
            onClick={() => onSymbolChange(sym)}
            className={`px-3 py-1 rounded text-xs font-mono transition-colors ${
              symbol === sym
                ? 'bg-[var(--color-bg)] text-[var(--color-text-bright)] border border-[var(--color-border)]'
                : 'text-[var(--color-text-dim)] hover:text-[var(--color-text)]'
            }`}
          >
            {sym.replace('_', '/')}
          </button>
        ))}
      </div>

      {/* Right: connection status */}
      <div className="flex items-center gap-3">
        <span className="font-mono text-xs text-[var(--color-text-dim)]">
          {messageCount.toLocaleString()} msgs
        </span>
        <div className="flex items-center gap-1.5">
          <span
            className={`inline-block w-2 h-2 rounded-full ${
              connected ? 'bg-[var(--color-bid)]' : 'bg-[var(--color-ask)] animate-pulse'
            }`}
          />
          <span className="text-xs text-[var(--color-text-dim)]">
            {connected ? 'Connected' : 'Reconnecting...'}
          </span>
        </div>
      </div>
    </header>
  );
}
