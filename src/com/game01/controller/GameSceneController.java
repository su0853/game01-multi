package com.game01.controller;

import com.game01.character.FastCharacter;
import com.game01.character.GameCharacter;
import com.game01.character.HighJumpCharacter;
import com.game01.platform.BasePlatform;
import com.game01.platform.NormalPlatform;
import com.game01.map.MapController;
import javafx.animation.AnimationTimer;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.AnchorPane;
import javafx.scene.paint.Color;
import javafx.scene.shape.Line;

import java.util.List;

public class GameSceneController {
    @FXML private AnchorPane mapRoot;
    @FXML private ScrollPane scroll; // 你可以直接在FXML裡設 ScrollPane fx:id="scroll"，內容是 mapRoot

    private GameCharacter player;
    private List<BasePlatform> platforms;

    private final double VIEW_W = 800;
    private final double VIEW_H = 600;
    private final double GRAVITY = 0.8;
    private final double WRAP_NUDGE = 5;
    private double mapW, mapH;

    @FXML
    private void initialize() {
        try {
            // 1. 讀取地圖
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/map/map.fxml"));
            AnchorPane loadedMap = loader.load();
            MapController mapCtrl = loader.getController();

            // 2. 把地圖所有元素加進 mapRoot
            mapRoot.getChildren().addAll(loadedMap.getChildren());

            // 3. 地圖尺寸
            mapH = mapRoot.getPrefHeight();
            mapW = mapRoot.getPrefWidth();

            // 4. 邊界線
            Line leftBoundary = new Line(0, 0, 0, mapH);
            leftBoundary.setStroke(Color.RED);
            leftBoundary.setStrokeWidth(2);
            Line rightBoundary = new Line(VIEW_W, 0, VIEW_W, mapH);
            rightBoundary.setStroke(Color.BLUE);
            rightBoundary.setStrokeWidth(2);
            mapRoot.getChildren().addAll(leftBoundary, rightBoundary);

            // 5. 平台列表
            platforms = mapCtrl.loadPlatforms();

         // 6. 隱形地面
            System.out.print(mapH+" "+mapW);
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

            // 7. 主角
            double startX = mapCtrl.getStartX();
            double startY = mapCtrl.getStartY();
            player = new FastCharacter(startX, startY);
            //player = new HighJumpCharacter(startX, startY);
            
            mapRoot.getChildren().add(player.getImageView());

            // 8. 初始鏡頭
            javafx.application.Platform.runLater(() -> {
                double v0 = player.getImageView().getY() / (mapH - VIEW_H);
                scroll.setVvalue(clamp(v0, 0, 1));
            });

            // 9. 鍵盤事件（綁在 scene 或 mapRoot 都可）
            mapRoot.setFocusTraversable(true);
            mapRoot.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.LEFT)  player.moveLeft();
                if (e.getCode() == KeyCode.RIGHT) player.moveRight();
                if (e.getCode() == KeyCode.UP)    player.jump();
            });
            mapRoot.setOnKeyReleased(e -> {
                if (e.getCode() == KeyCode.LEFT || e.getCode() == KeyCode.RIGHT)
                    player.stop();
            });

            // 10. 動畫循環（物理、碰撞、包裹、鏡頭）
            new AnimationTimer() {
                @Override
                public void handle(long now) {
                    double oldX = player.getImageView().getX();
                    double oldY = player.getImageView().getY();
                    //double oldY = player.getImageView().getLayoutY();

                    player.update(GRAVITY);

                    double charW = player.getImageView().getBoundsInParent().getWidth();
                    double charH = player.getImageView().getBoundsInParent().getHeight();
                    double worldX = player.getImageView().getX();

                    if (worldX + charW < 0) {
                        player.getImageView().setX(worldX + mapW + charW);
                        player.getImageView().setY(player.getImageView().getY() - WRAP_NUDGE);
                    } else if (worldX > mapW) {
                        player.getImageView().setX(worldX - (mapW + charW));
                        player.getImageView().setY(player.getImageView().getY() - WRAP_NUDGE);
                    }

                    for (BasePlatform plat : platforms) {
                    	//System.out.printf("platY=%.1f, platH=%.1f\n", plat.getLayoutY(), plat.getHeight());
                        if (!plat.isColliding(player)) continue;
                        double py = plat.getLayoutY();
                        //if (oldY + charH <= py && player.getImageView().getLayoutY() + charH >= py) {
                        if (oldY + charH <= py && player.getImageView().getY() + charH >= py) {
                            player.getImageView().setY(py - charH);
                            player.setVelocityY(0);
                            player.setOnGround(true);
                            plat.applyEffectTo(player);
                        }
                    }
                    double upperBound = VIEW_H * 0.5; // 頂端觸發區
                    double lowerBound = VIEW_H * 0.5; // 底端觸發區


                    double charY = player.getImageView().getY();
                    double scrollTop = scroll.getVvalue() * (mapH - VIEW_H);

                    if (charY - scrollTop < upperBound) {
                        // 角色超出上界，往上捲動，讓角色回到 upperBound
                        double newScroll = (charY - upperBound) / (mapH - VIEW_H);
                        scroll.setVvalue(clamp(newScroll, 0, 1));
                    } else if (charY - scrollTop > VIEW_H - lowerBound) {
                        // 角色超出下界，往下捲動，讓角色回到 VIEW_H - lowerBound
                        double newScroll = (charY - (VIEW_H - lowerBound)) / (mapH - VIEW_H);
                        scroll.setVvalue(clamp(newScroll, 0, 1));
                    }
                    // 其餘情況不用滾動

                }
            }.start();

        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }
}
