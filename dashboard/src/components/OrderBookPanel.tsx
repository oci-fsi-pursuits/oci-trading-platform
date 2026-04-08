import { Panel } from './Panel';
import type { MarketData } from '../types/exchange';

interface OrderBookPanelProps {
  data: MarketData | undefined;
}

export function OrderBookPanel({ data }: OrderBookPanelProps) {
  if (!data) {
    return (
      <Panel title="Order Book">
        <div className="flex items-center gap-2 text-[var(--color-text-dim)]">
          <span className="inline-block w-2 h-2 rounded-full bg-[var(--color-warning)] animate-pulse" />
          Awaiting market data
        </div>
      </Panel>
    );
  }

  return (
    <Panel title="Order Book">
      <div className="space-y-3">
        <div className="grid grid-cols-3 gap-2 text-xs text-[var(--color-text-dim)] uppercase tracking-wider font-mono">
          <span>Price</span>
          <span className="text-right">Quantity</span>
          <span className="text-right">Side</span>
        </div>

        {/* Best Ask */}
        <div className="grid grid-cols-3 gap-2 font-mono text-sm">
          <span className="text-[var(--color-ask)]">
            {formatPrice(data.bestAskPrice)}
          </span>
          <span className="text-right text-[var(--color-text)]">
            {formatQty(data.bestAskQuantity)}
          </span>
          <span className="text-right text-[var(--color-ask)] text-xs">ASK</span>
        </div>

        {/* Spread indicator */}
        <div className="border-t border-b border-[var(--color-border)] py-2 text-center">
          <span className="font-mono text-xs text-[var(--color-text-dim)]">
            Spread: ${data.bestAskPrice && data.bestBidPrice
              ? (data.bestAskPrice - data.bestBidPrice).toFixed(2)
              : '—'}
          </span>
        </div>

        {/* Best Bid */}
        <div className="grid grid-cols-3 gap-2 font-mono text-sm">
          <span className="text-[var(--color-bid)]">
            {formatPrice(data.bestBidPrice)}
          </span>
          <span className="text-right text-[var(--color-text)]">
            {formatQty(data.bestBidQuantity)}
          </span>
          <span className="text-right text-[var(--color-bid)] text-xs">BID</span>
        </div>

        {/* Last trade */}
        <div className="pt-3 border-t border-[var(--color-border)]">
          <div className="text-xs text-[var(--color-text-dim)] mb-1">Last Trade</div>
          <div className="font-mono text-lg text-[var(--color-text-bright)]">
            ${formatPrice(data.lastTradePrice)}
          </div>
          <div className="font-mono text-xs text-[var(--color-text-dim)]">
            {formatQty(data.lastTradeQuantity)} @ seq #{data.sequenceNumber}
          </div>
        </div>
      </div>
    </Panel>
  );
}

function formatPrice(price: number): string {
  if (!price) return '—';
  return price.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

function formatQty(qty: number): string {
  if (!qty) return '—';
  return qty.toFixed(4);
}
