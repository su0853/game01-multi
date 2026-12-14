package com.game01.character;

import javafx.scene.image.Image;
import javafx.scene.image.ImageView;

public abstract class GameCharacter {
    protected ImageView imgView;
    protected double velocityX = 0, velocityY = 0;
    protected double maxSpeedX = 5;
    protected double jumpStrength = -15;
    protected boolean onGround = false;
    public boolean isOnGround() {
		return onGround;
	}

	// 新增：摩擦力，預設 1.0（不改變速度）
    protected double friction = 1.0;

    public GameCharacter(String imagePath, double startX, double startY) {
        Image image = new Image(getClass().getResourceAsStream(imagePath));
        imgView = new ImageView(image);
        imgView.setFitWidth(40);
        imgView.setFitHeight(40);
        imgView.setPreserveRatio(true);
        imgView.setX(startX);
        imgView.setY(startY);
    }

    public ImageView getImageView() {
        return imgView;
    }

    public void moveLeft()   { velocityX = -maxSpeedX; }
    public void moveRight()  { velocityX =  maxSpeedX; }
    public void stop()       { velocityX = 0;           }

    public void jump() {
        if (onGround) {
            velocityY = jumpStrength;
            onGround = false;
        }
    }

    /** 讓平台改變摩擦力 */
    public void setFriction(double friction) {
        this.friction = friction;
    }

    public void setVelocityY(double vy) {
        this.velocityY = vy;
    }

    public void setOnGround(boolean g) {
        this.onGround = g;
    }

    public void update(double gravity) {
        // 套用摩擦力
        velocityX *= friction;
        // 每幀更新完畢後重置摩擦力
        friction = 1.0;

        imgView.setX(imgView.getX() + velocityX);
        velocityY += gravity;
        imgView.setY(imgView.getY() + velocityY);
    }
}
