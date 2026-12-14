package com.game01.controller;

import com.game01.SceneManager;
import com.game01.character.FastCharacter;
import com.game01.character.GameCharacter;
import com.game01.character.HighJumpCharacter;
import com.game01.map.MapController;
import com.game01.network.TestClient;
import com.game01.platform.BasePlatform;
import com.game01.platform.NormalPlatform;
import com.google.gson.Gson;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.AnchorPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;
import javafx.scene.shape.Rectangle;

import java.util.List;

public class GameSceneControllerMulti {
    @FXML private AnchorPane mapRoot;
    @FXML private ScrollPane scroll;

    private GameCharacter localPlayer;
    private GameCharacter remotePlayer;
    private TestClient client;
    private List<BasePlatform> platforms;
    private MapController mapCtrl;
    private double startX, startY;
    private double mapH, mapW;
    private String clientId;
    private String localType;
    private String remoteType;
    
    private double lastSentX = Double.NaN;
    private double lastSentY = Double.NaN;
    

    private Rectangle endPoint;
    private boolean hasReachedEnd = false;



    private final double GRAVITY = 0.8;
    private final double VIEW_H = 600;
    private final double VIEW_W = 800;
    private final double WRAP_NUDGE = 5;
    private final Gson gson = new Gson();

    // 必須在切換場景後呼叫，注入 client
    public void setClient(TestClient client) {
        this.client = client;
        client.addOnMessageListener(msg -> {
            try {
                // 處理 SWAP_POS
                if (msg.contains("\"type\":\"SWAP_POS\"")) {
                    Platform.runLater(this::swapPlayersPosition);
                    return;
                }
                // 處理 ALL_REACHED
                if (msg.contains("\"type\":\"ALL_REACHED\"")) {
                    Platform.runLater(() -> {
                        SceneManager.switchTo("End", (EndController ctrl) -> {
                            ctrl.setWin(true);
                            client.close();
                        });
                    });
                    return; // 必須有這個 return
                }
                // 處理位置同步
                PosMsg pos = gson.fromJson(msg, PosMsg.class);
                if (!pos.sender.equals(clientId)) {
                    Platform.runLater(() -> {
                        if (remotePlayer != null) {
                            remotePlayer.getImageView().setX(pos.x);
                            remotePlayer.getImageView().setY(pos.y);
                        }
                    });
                }
            } catch (Exception e) {
                System.out.println("[錯誤] 訊息格式錯誤: " + msg);
            }
        });

    }


    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    // 注入角色型態
    public void setCharacterTypes(String localType, String remoteType) {
        this.localType = localType;
        this.remoteType = remoteType;
    }

    // 初始化地圖、平台等（但不建立角色）
    @FXML
    public void initialize() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/map/map.fxml"));
            AnchorPane loadedMap = loader.load();
            this.mapCtrl = loader.getController();

            mapRoot.getChildren().addAll(loadedMap.getChildren());

            mapH = mapRoot.getPrefHeight();
            mapW = mapRoot.getPrefWidth();
            
            this.endPoint = mapCtrl.endPoint;


            scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scroll.setFocusTraversable(false);

            Line leftBoundary = new Line(0, 0, 0, mapH);
            leftBoundary.setStroke(Color.RED);
            leftBoundary.setStrokeWidth(2);
            Line rightBoundary = new Line(VIEW_W, 0, VIEW_W, mapH);
            rightBoundary.setStroke(Color.BLUE);
            rightBoundary.setStrokeWidth(2);
            mapRoot.getChildren().addAll(leftBoundary, rightBoundary);
            ////////////

            platforms = mapCtrl.loadPlatforms();            
            NormalPlatform ground = new NormalPlatform(0, mapH - 10, mapW, 10);
            ground.setFill(Color.TRANSPARENT);
            platforms.add(ground);
            mapRoot.getChildren().add(ground);
            // 6. 隱形地面
            NormalPlatform ground2 = new NormalPlatform(0, mapH - 150, mapW/4, 10);
            ground2.setFill(Color.TRANSPARENT);
            platforms.add(ground2);
            mapRoot.getChildren().add(ground2);
            
            NormalPlatform ground3 = new NormalPlatform(mapW-100, mapH -50,10, 10);
            platforms.add(ground3);
            mapRoot.getChildren().add(ground3);
            
            NormalPlatform ground4 = new NormalPlatform(5+mapW/2, mapH - 250,mapW/2-150, 10);
            ground4.setFill(Color.RED);
            platforms.add(ground4);
            mapRoot.getChildren().add(ground4);
            
            NormalPlatform ground5 = new NormalPlatform(0, mapH - 250,110, 10);
            platforms.add(ground5);
            mapRoot.getChildren().add(ground5);

            NormalPlatform ground6 = new NormalPlatform(5+mapW/2, mapH - 350, mapW/2-200, 10);
            platforms.add(ground6);
            mapRoot.getChildren().add(ground6);

            NormalPlatform ground7 = new NormalPlatform(mapW/2+120, mapH - 490, mapW/2-220, 10);
            platforms.add(ground7);
            ground7.setFill(Color.BLUE);
            mapRoot.getChildren().add(ground7);


            NormalPlatform ground10 = new NormalPlatform(mapW/2+300, mapH - 700, mapW/2-170, 10);
            platforms.add(ground10);
            ground10.setFill(Color.CHOCOLATE);
            mapRoot.getChildren().add(ground10);


            NormalPlatform ground11 = new NormalPlatform(0, mapH - 550, mapW/2-170, 10);
            platforms.add(ground11);
            ground11.setFill(Color.ANTIQUEWHITE);
            mapRoot.getChildren().add(ground11);

            NormalPlatform ground14 = new NormalPlatform(50, mapH - 430, mapW/2-280, 10);
            platforms.add(ground14);
            ground14.setFill(Color.AQUA);
            mapRoot.getChildren().add(ground14);

            NormalPlatform ground8 = new NormalPlatform(mapW/2-100, mapH - 650, mapW/2-150, 10);
            platforms.add(ground8);
            mapRoot.getChildren().add(ground8);

            NormalPlatform ground9 = new NormalPlatform(mapW/2-150, mapH - 790, mapW/2-130, 10);
            platforms.add(ground9);
            mapRoot.getChildren().add(ground9);
            
            NormalPlatform ground13 = new NormalPlatform(0, mapH -920, mapW, 10);
            ground13.setFill(Color.TRANSPARENT);
            platforms.add(ground13);
            mapRoot.getChildren().add(ground13);
            //////////////
            ////////////
            // 把 startX, startY 存起來供 setupGame 用
            this.startX = mapCtrl.getStartX();
            this.startY = mapCtrl.getStartY();

            // mapRoot 搶焦點
            mapRoot.setOnMouseClicked(event -> mapRoot.requestFocus());
            mapRoot.setFocusTraversable(true);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    // 遊戲正式開始，建立角色、設置事件、啟動畫面更新
    public void setupGame() {
        // 1. 建立角色（用注入型態）
        localPlayer = createCharacterByType(localType, startX, startY);
        mapRoot.getChildren().add(localPlayer.getImageView());

        remotePlayer = createCharacterByType(remoteType, startX + 100, startY);
        mapRoot.getChildren().add(remotePlayer.getImageView());

        // 2. 設定鍵盤事件
        mapRoot.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.LEFT) {
                //System.out.println("按下左鍵");
                localPlayer.moveLeft();
            }
            if (e.getCode() == KeyCode.RIGHT) localPlayer.moveRight();
            if (e.getCode() == KeyCode.UP) localPlayer.jump();
            if (e.getCode() == KeyCode.DOWN) {
                //System.out.println("按下下鍵（預期會交換）");
                client.sendMessage(gson.toJson(new SwapMsg()));
            }
            e.consume();
        });


        mapRoot.setOnKeyReleased(e -> {
            if (e.getCode() == KeyCode.LEFT || e.getCode() == KeyCode.RIGHT) localPlayer.stop();
            e.consume();
        });
        scroll.setOnKeyPressed(event -> {
            switch (event.getCode()) {
                case LEFT, RIGHT, UP, DOWN -> event.consume();
            }
        });
        scroll.setFocusTraversable(false);

        // 3. 讓 mapRoot 拿到焦點，畫面卷動到角色初始位置
        Platform.runLater(() -> {
            mapRoot.requestFocus();
            double v0 = localPlayer.getImageView().getY() / (mapH - VIEW_H);
            scroll.setVvalue(clamp(v0, 0, 1));
        });

        // 4. 啟動畫面刷新動畫（物理、碰撞、同步）
        new AnimationTimer() {
            @Override
            public void handle(long now) {
                double oldX = localPlayer.getImageView().getX();
                double oldY = localPlayer.getImageView().getY();

                localPlayer.update(GRAVITY);

                double charW = localPlayer.getImageView().getBoundsInParent().getWidth();
                double charH = localPlayer.getImageView().getBoundsInParent().getHeight();
                double worldX = localPlayer.getImageView().getX();

                if (worldX + charW < 0) {
                    localPlayer.getImageView().setX(worldX + mapW + charW);
                    localPlayer.getImageView().setY(localPlayer.getImageView().getY() - WRAP_NUDGE);
                } else if (worldX > mapW) {
                    localPlayer.getImageView().setX(worldX - (mapW + charW));
                    localPlayer.getImageView().setY(localPlayer.getImageView().getY() - WRAP_NUDGE);
                }

                for (BasePlatform plat : platforms) {
                    if (!plat.isColliding(localPlayer)) continue;
                    double py = plat.getLayoutY();
                    if (oldY + charH <= py && localPlayer.getImageView().getY() + charH >= py) {
                        localPlayer.getImageView().setY(py - charH);
                        localPlayer.setVelocityY(0);
                        localPlayer.setOnGround(true);
                        plat.applyEffectTo(localPlayer);
                    }
                }
             // 調整滾動視角，讓角色保持在畫面下方 2/3 高度
                double targetOnScreenY = VIEW_H * 2.0 / 3.0;
                double vVal = (localPlayer.getImageView().getY() - targetOnScreenY) / (mapH - VIEW_H);
                scroll.setVvalue(clamp(vVal, 0, 1));


                // 傳送座標訊息

                double curX = localPlayer.getImageView().getX();
                double curY = localPlayer.getImageView().getY();

                if (client != null && (curX != lastSentX || curY != lastSentY)) {
                    PosMsg pos = new PosMsg(clientId, curX, curY);
                    String msg = gson.toJson(pos);
                    client.sendMessage(msg);
                    lastSentX = curX;
                    lastSentY = curY;
                    //System.out.printf("[傳送] x=%.1f, y=%.1f\n", pos.x, pos.y);
                }
                
             // 檢查是否已到終點
                if (!hasReachedEnd && isColliding(localPlayer.getImageView(), endPoint)) {
                    hasReachedEnd = true;
                    // 發送到達終點訊息
                    System.out.print("11111111111111");
                    client.sendMessage(gson.toJson(new EndMsg(clientId, "REACH_END")));
                }

                
                
            }
        }.start();
    }
    private boolean isColliding(javafx.scene.image.ImageView img, javafx.scene.shape.Rectangle rect) {
        return img.getBoundsInParent().intersects(rect.getBoundsInParent());
    }


    // 依角色型態產生角色
    private GameCharacter createCharacterByType(String type, double x, double y) {
        switch (type) {
            case "FAST":
                return new FastCharacter(x, y);
            case "HIGH_JUMP":
                return new HighJumpCharacter(x, y);
            default:
                throw new IllegalArgumentException("Unknown character type: " + type);
        }
    }
    private void swapPlayersPosition() {
        if (localPlayer == null || remotePlayer == null) return;
        //if (localPlayer.isOnGround() || remotePlayer.isOnGround()) {

            double tmpX = localPlayer.getImageView().getX();
            double tmpY = localPlayer.getImageView().getY();
            localPlayer.getImageView().setX(remotePlayer.getImageView().getX());
            localPlayer.getImageView().setY(remotePlayer.getImageView().getY());
            remotePlayer.getImageView().setX(tmpX);
            remotePlayer.getImageView().setY(tmpY);
        //}
    }


    private double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
    static class SwapMsg {
        String type = "SWAP_POS";
    }


    static class PosMsg {
        String sender;
        double x, y;
        PosMsg(String s, double x, double y) {
            this.sender = s;
            this.x = x;
            this.y = y;
        }
    }
    static class EndMsg {
        String sender, type;
        EndMsg(String sender, String type) {
            this.sender = sender; this.type = type;
        }
    }

}
