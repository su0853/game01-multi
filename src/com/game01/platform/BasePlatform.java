package com.game01.platform;

import com.game01.character.GameCharacter;
import javafx.scene.paint.Color;
import javafx.scene.shape.Rectangle;

public abstract class BasePlatform extends Rectangle {
    public BasePlatform(double x, double y, double width, double height, Color fill) {
        super(width, height);
        setLayoutX(x);
        setLayoutY(y);
        setFill(fill);
        setStroke(Color.BLACK);
    }

    /** 角色踩上平台時呼叫，讓平台能對角色產生效果 */
    public abstract void applyEffectTo(GameCharacter player);

    /** 判斷與角色是否相交 */
    public boolean isColliding(GameCharacter player) {
        return player.getImageView().getBoundsInParent()
                     .intersects(this.getBoundsInParent());
    }
}
