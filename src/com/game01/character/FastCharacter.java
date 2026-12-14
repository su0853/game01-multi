package com.game01.character;

public class FastCharacter extends GameCharacter {
    public FastCharacter(double x, double y) {
        super("/img/characters/fast.png", x, y);
        this.maxSpeedX = 8; // 更快
        //this.jumpStrength = -40; // 跳更高
    }
}
