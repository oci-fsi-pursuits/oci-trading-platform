import { useEffect, useState } from 'react';
import type { Execution, LatencyStats, MarketData } from '../types/exchange';

type Status = 'healthy' | 'issue' | 'pending';

interface ComponentCheck {
  name: string;
  status: Status;
  detail: string;
  responseTime: string;
}

interface StatusPageProps {
  connected: boolean;
  marketData: Record<string, MarketData>;
  trades: Execution[];
  latency: LatencyStats;
}

const DOT_COLOR: Record<Status, string> = {
  healthy: 'var(--color-bid)',
  issue: 'var(--color-ask)',
  pending: 'var(--color-text-dim)',
};

const STATUS_LABEL: Record<Status, string> = {
  healthy: 'HEALTHY',
  issue: 'DOWN',
  pending: 'PHASE TBD',
};

function deriveChecks(props: StatusPageProps): ComponentCheck[] {
  const { connected, marketData, trades, latency } = props;
  const hasMarketData = Object.keys(marketData).length > 0;
  const hasTradeData = trades.length > 0;
  const responseTime = latency.p99 > 0
    ? `${(latency.p99 / 1_000).toFixed(1)} us`
    : '\u2014';

  return [
    {
      name: 'WebSocket Bridge',
      status: connected ? 'healthy' : 'issue',
      detail: connected ? 'Connected to gateway' : 'Connection lost',
      responseTime,
    },
    {
      name: 'Market Data',
      status: hasMarketData ? 'healthy' : 'issue',
      detail: hasMarketData
        ? `${Object.keys(marketData).length} symbol(s) streaming`
        : 'No market data received',
      responseTime: '\u2014',
    },
    {
      name: 'Matching Engine',
      status: hasTradeData ? 'healthy' : 'issue',
      detail: hasTradeData
        ? `${trades.length} executions recorded`
        : 'No executions yet',
      responseTime,
    },
    {
      name: 'Dashboard WS',
      status: connected ? 'healthy' : 'issue',
      detail: connected ? 'Local socket open' : 'Disconnected',
      responseTime: '\u2014',
    },
    {
      name: 'Aeron Archive',
      status: 'pending',
      detail: 'Phase 2 \u2014 not yet deployed',
      responseTime: '\u2014',
    },
    {
      name: 'Cluster Nodes',
      status: 'pending',
      detail: 'Phase 3 \u2014 not yet deployed',
      responseTime: '\u2014',
    },
  ];
}

export function StatusPage(props: StatusPageProps) {
  const [checks, setChecks] = useState<ComponentCheck[]>(() => deriveChecks(props));

  useEffect(() => {
    setChecks(deriveChecks(props));
    const interval = setInterval(() => setChecks(deriveChecks(props)), 5_000);
    return () => clearInterval(interval);
  }, [props.connected, props.marketData, props.trades, props.latency]);

  const activeChecks = checks.filter(c => c.status !== 'pending');
  const issueCount = activeChecks.filter(c => c.status === 'issue').length;
  const headerText = issueCount === 0
    ? 'ALL SYSTEMS GO'
    : `${issueCount} ISSUE${issueCount > 1 ? 'S' : ''} DETECTED`;
  const headerColor = issueCount === 0 ? 'var(--color-bid)' : 'var(--color-ask)';

  return (
    <div
      style={{
        background: 'var(--color-bg)',
        minHeight: '100vh',
        fontFamily: 'var(--font-mono)',
        color: 'var(--color-text)',
        padding: '2rem',
      }}
    >
      <a
        href="#/"
        style={{ color: 'var(--color-text-dim)', fontSize: '0.75rem', textDecoration: 'none' }}
      >
        &larr; BACK TO DASHBOARD
      </a>

      <h1
        style={{
          color: headerColor,
          fontSize: '1.75rem',
          fontWeight: 700,
          margin: '1.5rem 0 0.25rem',
          letterSpacing: '0.05em',
        }}
      >
        {headerText}
      </h1>
      <p style={{ color: 'var(--color-text-dim)', fontSize: '0.75rem', margin: '0 0 2rem' }}>
        Machu Picchu Exchange &mdash; Health Check
      </p>

      <div style={{ display: 'grid', gap: '0.5rem', maxWidth: '720px' }}>
        {checks.map(c => (
          <div
            key={c.name}
            style={{
              display: 'grid',
              gridTemplateColumns: '1.25rem 1fr auto',
              alignItems: 'center',
              gap: '0.75rem',
              padding: '0.625rem 0.75rem',
              background: 'var(--color-bg-panel)',
              border: '1px solid var(--color-border)',
              borderRadius: '4px',
              fontSize: '0.8125rem',
            }}
          >
            <span
              style={{
                width: '0.5rem',
                height: '0.5rem',
                borderRadius: '50%',
                background: DOT_COLOR[c.status],
                display: 'inline-block',
              }}
            />
            <span>
              <span style={{ color: 'var(--color-text-bright)', marginRight: '0.75rem' }}>
                {c.name}
              </span>
              <span style={{ color: 'var(--color-text-dim)' }}>
                {c.detail}
              </span>
            </span>
            <span style={{ color: DOT_COLOR[c.status], fontSize: '0.6875rem' }}>
              {STATUS_LABEL[c.status]}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
}
