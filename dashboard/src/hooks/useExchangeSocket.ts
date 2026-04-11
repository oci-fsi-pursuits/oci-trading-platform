import { useCallback, useEffect, useRef, useState } from 'react';
import type { ExchangeMessage, Execution, LatencyStats, MarketData } from '../types/exchange';

const MAX_TRADES = 100;
const MAX_LATENCY_SAMPLES = 500;
const RECONNECT_INTERVAL_MS = 2000;
const RENDER_INTERVAL_MS = 100;

const EMPTY_STATS: LatencyStats = { count: 0, p50: 0, p99: 0, p999: 0, samples: [] };

export interface ExchangeState {
  connected: boolean;
  marketData: Record<string, MarketData>;
  trades: Execution[];
  matchingLatency: LatencyStats;
  e2eLatency: LatencyStats;
  messageCount: number;
  latestTimestamps: {
    ingestNs: number;
    publishNs: number;
    matchNs: number;
    egressNs: number;
  };
}

/** Circular buffer for latency samples — O(1) insert, avoids shift() */
class LatencyBuffer {
  private readonly buf: number[];
  private writeIdx = 0;
  private size = 0;
  private readonly capacity: number;

  constructor(capacity: number) {
    this.capacity = capacity;
    this.buf = new Array(capacity).fill(0);
  }

  push(value: number): void {
    this.buf[this.writeIdx] = value;
    this.writeIdx = (this.writeIdx + 1) % this.capacity;
    if (this.size < this.capacity) this.size++;
  }

  /** Return sorted copy for percentile computation */
  toSorted(): number[] {
    if (this.size === 0) return [];
    const arr = this.size < this.capacity
      ? this.buf.slice(0, this.size)
      : [...this.buf];
    return arr.sort((a, b) => a - b);
  }

  get count(): number {
    return this.size;
  }
}

function computeStats(buffer: LatencyBuffer): LatencyStats {
  const sorted = buffer.toSorted();
  if (sorted.length === 0) return EMPTY_STATS;
  return {
    count: sorted.length,
    p50: sorted[Math.floor(sorted.length * 0.5)] ?? 0,
    p99: sorted[Math.floor(sorted.length * 0.99)] ?? 0,
    p999: sorted[Math.floor(sorted.length * 0.999)] ?? 0,
    samples: sorted,
  };
}

export function useExchangeSocket(url: string): ExchangeState {
  const [state, setState] = useState<ExchangeState>({
    connected: false,
    marketData: {},
    trades: [],
    matchingLatency: EMPTY_STATS,
    e2eLatency: EMPTY_STATS,
    messageCount: 0,
    latestTimestamps: { ingestNs: 0, publishNs: 0, matchNs: 0, egressNs: 0 },
  });

  const wsRef = useRef<WebSocket | null>(null);

  // Mutable refs for hot-path data — no React re-renders on WS messages
  const matchingBuf = useRef(new LatencyBuffer(MAX_LATENCY_SAMPLES));
  const e2eBuf = useRef(new LatencyBuffer(MAX_LATENCY_SAMPLES));
  const tradesRef = useRef<Execution[]>([]);
  const marketDataRef = useRef<Record<string, MarketData>>({});
  const countRef = useRef(0);
  const connectedRef = useRef(false);
  const timestampsRef = useRef({ ingestNs: 0, publishNs: 0, matchNs: 0, egressNs: 0 });
  const dirtyRef = useRef(false);

  const connect = useCallback(() => {
    if (wsRef.current?.readyState === WebSocket.OPEN) return;

    const ws = new WebSocket(url);
    wsRef.current = ws;

    ws.onopen = () => {
      connectedRef.current = true;
      dirtyRef.current = true;
    };
    ws.onclose = () => {
      connectedRef.current = false;
      dirtyRef.current = true;
      setTimeout(connect, RECONNECT_INTERVAL_MS);
    };
    ws.onerror = (e) => {
      console.warn('Exchange WS error:', e);
      ws.close();
    };

    ws.onmessage = (event) => {
      let msg: ExchangeMessage;
      try {
        msg = JSON.parse(event.data);
      } catch {
        console.warn('Exchange WS: malformed message', event.data);
        return;
      }
      countRef.current++;
      dirtyRef.current = true;

      if (msg.type === 'marketData') {
        marketDataRef.current = { ...marketDataRef.current, [msg.symbol]: msg };
      } else if (msg.type === 'execution') {
        if (msg.status === 'FILLED' || msg.status === 'PARTIALLY_FILLED') {
          const prev = tradesRef.current;
          tradesRef.current = [msg, ...prev].slice(0, MAX_TRADES);

          if (msg.matchLatencyNs > 0) {
            matchingBuf.current.push(msg.matchLatencyNs);
          }
          if (msg.e2eLatencyNs != null && msg.e2eLatencyNs > 0) {
            e2eBuf.current.push(msg.e2eLatencyNs);
          }

          timestampsRef.current = {
            ingestNs: msg.ingestNs,
            publishNs: msg.publishNs,
            matchNs: msg.matchNs,
            egressNs: msg.egressNs,
          };
        }
      }
    };
  }, [url]);

  // 100ms render tick — batches all DOM updates
  useEffect(() => {
    const interval = setInterval(() => {
      if (!dirtyRef.current) return;
      dirtyRef.current = false;

      setState({
        connected: connectedRef.current,
        marketData: marketDataRef.current,
        trades: tradesRef.current,
        matchingLatency: computeStats(matchingBuf.current),
        e2eLatency: computeStats(e2eBuf.current),
        messageCount: countRef.current,
        latestTimestamps: { ...timestampsRef.current },
      });
    }, RENDER_INTERVAL_MS);

    return () => clearInterval(interval);
  }, []);

  useEffect(() => {
    connect();
    return () => {
      wsRef.current?.close();
    };
  }, [connect]);

  return state;
}
