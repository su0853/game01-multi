package com.game01.platform;

import com.game01.character.GameCharacter;
import javafx.scene.paint.Color;

public class NormalPlatform extends BasePlatform {
    public NormalPlatform(double x, double y, double w, double h) {
        super(x, y, w, h, Color.GRAY);
    }
    @Override
    public void applyEffectTo(GameCharacter player) {
        // 無特效
    }
}
