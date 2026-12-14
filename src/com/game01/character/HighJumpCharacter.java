package com.game01.character;

public class HighJumpCharacter extends GameCharacter {
    public HighJumpCharacter(double x, double y) {
        super("/img/characters/jumper.png", x, y);
        this.maxSpeedX = 4; // 更快
        this.jumpStrength = -18; // 跳更高
    }
}
