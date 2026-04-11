export interface MarketData {
  type: 'marketData';
  symbol: string;
  bestBidPrice: number;
  bestBidQuantity: number;
  bestAskPrice: number;
  bestAskQuantity: number;
  lastTradePrice: number;
  lastTradeQuantity: number;
  sequenceNumber: number;
  timestampNs: number;
}

export interface Execution {
  type: 'execution';
  orderId: number;
  agentId: number;
  symbol: string;
  side: string;
  status: string;
  price: number;
  quantity: number;
  lastFillPrice: number;
  lastFillQuantity: number;
  remainingQuantity: number;
  matchLatencyNs: number;
  egressNs: number;
  ingestNs: number;
  publishNs: number;
  matchNs: number;
  e2eLatencyNs?: number;
}

export interface Heartbeat {
  type: 'heartbeat';
  sourceId: number;
  sequenceNumber: number;
  timestampNs: number;
}

export type ExchangeMessage = MarketData | Execution | Heartbeat;

export interface LatencyStats {
  count: number;
  p50: number;
  p99: number;
  p999: number;
  samples: number[];
}
