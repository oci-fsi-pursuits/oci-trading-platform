import { Panel } from './Panel';
import type { Execution } from '../types/exchange';

interface TradeTapeProps {
  trades: Execution[];
}

export function TradeTape({ trades }: TradeTapeProps) {
  return (
    <Panel title="Trade Tape">
      {trades.length === 0 ? (
        <div className="text-[var(--color-text-dim)]">
          Waiting for first trade...
        </div>
      ) : (
        <div className="space-y-0 max-h-64 overflow-y-auto">
          <div className="grid grid-cols-5 gap-2 text-xs text-[var(--color-text-dim)] uppercase tracking-wider font-mono mb-2 sticky top-0 bg-[var(--color-bg-panel)]">
            <span>Time</span>
            <span>Symbol</span>
            <span>Side</span>
            <span className="text-right">Price</span>
            <span className="text-right">Qty</span>
          </div>
          {trades.map((trade, i) => (
            <div
              key={`${trade.orderId}-${i}`}
              className="grid grid-cols-5 gap-2 font-mono text-xs py-1 border-b border-[var(--color-border)] last:border-b-0"
            >
              <span className="text-[var(--color-text-dim)]">
                {formatTime(trade.egressNs)}
              </span>
              <span className="text-[var(--color-text)]">
                {trade.symbol.replace('_', '/')}
              </span>
              <span className={trade.side === 'BUY' ? 'text-[var(--color-bid)]' : 'text-[var(--color-ask)]'}>
                {trade.side}
              </span>
              <span className="text-right text-[var(--color-text)]">
                {trade.lastFillPrice.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}
              </span>
              <span className="text-right text-[var(--color-text-dim)]">
                {trade.lastFillQuantity.toFixed(4)}
              </span>
            </div>
          ))}
        </div>
      )}
    </Panel>
  );
}

function formatTime(ns: number): string {
  // Just show a relative sequence for now
  const ms = Math.floor(ns / 1_000_000) % 100_000;
  return `...${ms.toString().padStart(5, '0')}`;
}
