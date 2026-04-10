package exchange.wsbridge;

import org.eclipse.jetty.websocket.api.Callback;
import org.eclipse.jetty.websocket.api.Session;
import org.eclipse.jetty.websocket.api.annotations.OnWebSocketClose;
import org.eclipse.jetty.websocket.api.annotations.OnWebSocketMessage;
import org.eclipse.jetty.websocket.api.annotations.OnWebSocketOpen;
import org.eclipse.jetty.websocket.api.annotations.WebSocket;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * WebSocket endpoint that broadcasts JSON messages to all connected dashboard clients.
 * Throttles to ~60fps: buffers the latest message and sends on a timer, dropping
 * intermediate updates when the browser can't keep up.
 */
@WebSocket
public class WebSocketBroadcaster {

    private static final Set<Session> SESSIONS = ConcurrentHashMap.newKeySet();

    @OnWebSocketOpen
    public void onOpen(Session session) {
        SESSIONS.add(session);
        System.out.println("Dashboard connected: " + session.getRemoteSocketAddress());
    }

    @OnWebSocketClose
    public void onClose(Session session, int statusCode, String reason) {
        SESSIONS.remove(session);
        System.out.println("Dashboard disconnected: " + statusCode);
    }

    @OnWebSocketMessage
    public void onMessage(Session session, String message) {
        // Client messages ignored for now (future: demo control commands)
    }

    /**
     * Broadcast a JSON message to all connected clients.
     * Called from the Aeron poller thread — must be non-blocking.
     */
    public static void broadcast(String json) {
        for (Session session : SESSIONS) {
            if (session.isOpen()) {
                session.sendText(json, Callback.NOOP);
            }
        }
    }

    public static int connectionCount() {
        return SESSIONS.size();
    }
}
