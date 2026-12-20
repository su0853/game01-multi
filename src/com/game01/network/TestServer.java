package com.game01.network;

import org.java_websocket.WebSocket;
import org.java_websocket.handshake.ClientHandshake;
import org.java_websocket.server.WebSocketServer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.InetSocketAddress;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class TestServer extends WebSocketServer {
    private final Map<String,String> choices = new ConcurrentHashMap<>();
    private final int maxPlayers = 2;
    Set<String> arrivedClients = new HashSet<>();
    private volatile boolean started = false; // 雙方選角完成、已送出 START

    public TestServer(int port) {
        super(new InetSocketAddress(port));
    }

    @Override
    public void onOpen(WebSocket conn, ClientHandshake handshakedata) {}

    @Override
    public void onClose(WebSocket conn, int code, String reason, boolean remote) {}

    @Override
    public void onMessage(WebSocket conn, String message) {
        try {
            if (message.trim().startsWith("{")) {
                JsonObject obj = JsonParser.parseString(message).getAsJsonObject();
                if (obj.has("role")) {
                    // 選角訊息
                    if (started) {
                        // 遊戲已開始:選角已鎖定,忽略後續選角訊息(F1)
                        System.out.println("⚠️ 遊戲已開始,忽略選角訊息: " + message);
                    } else {
                        String sender = obj.get("sender").getAsString();
                        String role = obj.get("role").getAsString();
                        choices.put(sender, role);
                        broadcast(message); // 廣播選角訊息給所有人
                        if (choices.size() >= maxPlayers) {
                            started = true; // START 只會送出一次
                            broadcast("START");
                        }
                    }
                } else if (obj.has("x") && obj.has("y")) {
                    // 位置同步訊息
                    broadcast(message); // 直接廣播座標
                } else if (obj.has("type") && "SWAP_POS".equals(obj.get("type").getAsString())) {
                    // 新增：交換位置訊息
                    broadcast(message); // 直接廣播 SWAP_POS 給所有人
                }else if (obj.has("type") && "REACH_END".equals(obj.get("type").getAsString())) {
                    String sender = obj.get("sender").getAsString();
                    arrivedClients.add(sender);
                    if (arrivedClients.size() >= maxPlayers) {
                        broadcast("{\"type\":\"ALL_REACHED\"}");
                        arrivedClients.clear(); // 下一局可重用
                    }
                }else {
                    System.out.println("⚠️ 不明的訊息格式: " + message);
                }
            } else {
                System.out.println("⚠️ 收到非 JSON 訊息: " + message);
            }
        } catch (Exception e) {
            System.out.println("⚠️ 訊息解析失敗: " + message);
            e.printStackTrace();
        }
    }



    @Override
    public void onError(WebSocket conn, Exception ex) {
        ex.printStackTrace();
    }

    @Override
    public void onStart() {}
}
