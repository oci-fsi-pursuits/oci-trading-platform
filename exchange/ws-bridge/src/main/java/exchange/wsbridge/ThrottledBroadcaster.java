package exchange.wsbridge;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Throttles WebSocket broadcasts to ~60fps. Stores the latest message
 * atomically; a timer thread sends the most recent value at fixed intervals.
 *
 * This prevents overwhelming the browser during 100k+ msg/sec bursts
 * while ensuring the dashboard always shows the latest state.
 */
public final class ThrottledBroadcaster implements Runnable {

    private static final long FRAME_INTERVAL_NS = 16_666_667L; // ~60fps

    private final AtomicReference<String> latestMarketData = new AtomicReference<>();
    private final AtomicReference<String> latestExecution = new AtomicReference<>();
    private volatile boolean running = true;

    /**
     * Accept a JSON message from the Aeron decoder. Stores atomically (latest wins).
     */
    public void accept(String json) {
        if (json.startsWith("{\"type\":\"marketData\"")) {
            latestMarketData.set(json);
        } else {
            // Executions, heartbeats — send immediately (lower volume)
            WebSocketBroadcaster.broadcast(json);
        }
    }

    /**
     * Timer loop: runs on a dedicated thread, sends latest market data at 60fps.
     */
    @Override
    public void run() {
        while (running) {
            String md = latestMarketData.getAndSet(null);
            if (md != null && WebSocketBroadcaster.connectionCount() > 0) {
                WebSocketBroadcaster.broadcast(md);
            }

            long sleepNs = FRAME_INTERVAL_NS;
            long start = System.nanoTime();
            while (System.nanoTime() - start < sleepNs) {
                Thread.onSpinWait();
            }
        }
    }

    public void stop() {
        running = false;
    }
}
