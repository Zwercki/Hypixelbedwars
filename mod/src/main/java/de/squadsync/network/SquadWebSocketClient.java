package de.squadsync.network;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;

/**
 * Non-blocking WebSocket client bound to a specific connection generation
 * so stale callbacks from replaced sockets are safely ignored.
 */
public class SquadWebSocketClient extends WebSocketClient {

    private final SquadManager manager;
    private final long generation;

    public SquadWebSocketClient(URI serverUri, SquadManager manager, long generation) throws Exception {
        super(serverUri);
        this.manager = manager;
        this.generation = generation;
        this.setConnectionLostTimeout(30);

        if ("wss".equalsIgnoreCase(serverUri.getScheme())) {
            this.setSocketFactory(SslHelper.getSocketFactory());
        }
    }

    @Override
    public void onOpen(ServerHandshake handshakedata) {
        manager.handleOpen(generation);
    }

    @Override
    public void onMessage(String message) {
        manager.handleMessage(generation, message);
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
        manager.handleClose(generation, code, reason, remote);
    }

    @Override
    public void onError(Exception ex) {
        manager.handleError(generation, ex);
    }
}
