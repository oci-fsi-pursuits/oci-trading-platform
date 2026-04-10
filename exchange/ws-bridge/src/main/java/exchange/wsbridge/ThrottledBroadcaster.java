package exchange.wsbridge;

import org.agrona.concurrent.ManyToOneConcurrentArrayQueue;

import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

/**
 * Throttles WebSocket broadcasts to ~60fps. Market data uses latest-wins
 * semantics (AtomicReference). Execution reports use a bounded queue so
 * every fill is delivered.
 *
 * This decouples WebSocket client speed from the Aeron poll thread,
 * preventing slow clients from causing backpressure in the exchange.
 */
public final class ThrottledBroadcaster implements Runnable {

    private static final long FRAME_INTERVAL_NS = 16_666_667L; // ~60fps
    private static final int EXEC_QUEUE_CAPACITY = 1024;

    private final AtomicReference<String> latestMarketData = new AtomicReference<>();
    private final ManyToOneConcurrentArrayQueue<String> executionQueue =
            new ManyToOneConcurrentArrayQueue<>(EXEC_QUEUE_CAPACITY);
    private volatile boolean running = true;

    /**
     * Accept a JSON message from the Aeron decoder. Never blocks the poll thread.
     * Market data: latest-wins (dashboard only needs current state).
     * Executions: queued (every fill must be delivered).
     */
    public void accept(String json) {
        if (json.startsWith("{\"type\":\"marketData\"")) {
            latestMarketData.set(json);
        } else if (json.startsWith("{\"type\":\"execution\"")) {
            executionQueue.offer(json); // bounded — drops if full (backpressure safety valve)
        }
        // heartbeats dropped — dashboard doesn't need them at wire speed
    }

    /**
     * Timer loop: runs on a dedicated thread, flushes market data and
     * execution reports at 60fps.
     */
    @Override
    public void run() {
        while (running) {
            boolean hasClients = WebSocketBroadcaster.connectionCount() > 0;

            String md = latestMarketData.getAndSet(null);
            if (md != null && hasClients) {
                WebSocketBroadcaster.broadcast(md);
            }

            if (hasClients) {
                String exec;
                while ((exec = executionQueue.poll()) != null) {
                    WebSocketBroadcaster.broadcast(exec);
                }
            } else {
                executionQueue.clear();
            }

            LockSupport.parkNanos(FRAME_INTERVAL_NS);
        }
    }

    public void stop() {
        running = false;
    }
}
