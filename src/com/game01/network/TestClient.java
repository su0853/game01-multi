package com.game01.network;

import org.java_websocket.client.WebSocketClient;
import org.java_websocket.handshake.ServerHandshake;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class TestClient extends WebSocketClient {
    private final List<Consumer<String>> onMessageCallbacks = new ArrayList<>();

    public TestClient(URI serverUri) {
        super(serverUri);
    }

    /** 加入一個新的訊息監聽者 */
    public void addOnMessageListener(Consumer<String> callback) {
        onMessageCallbacks.add(callback);
    }

    @Override
    public void onOpen(ServerHandshake handshakedata) {
        System.out.println("連線至伺服器: " + getURI());
    }

    @Override
    public void onMessage(String message) {
        System.out.println("收到伺服器消息: " + message);
        for (Consumer<String> callback : onMessageCallbacks) {
            callback.accept(message);
        }
    }

    public void sendMessage(String msg) {
        if (this.isOpen()) {
            this.send(msg);
        } else {
            System.out.println("尚未連線，無法發送訊息。");
        }
    }

    @Override
    public void onClose(int code, String reason, boolean remote) {
        System.out.println("與伺服器器斷開: " + reason);
    }

    @Override
    public void onError(Exception ex) {
        ex.printStackTrace();
    }
}
