package com.game01.controller;

import com.game01.SceneManager;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.Button;

public class EndController {
    @FXML private Label titleLabel, messageLabel;
    @FXML private Button okButton;

    // 這個方法是讓外部呼叫時設定結局用
    public void setWin(boolean win) {
        titleLabel.setText(win ? "過關！" : "失敗！");
        messageLabel.setText(win ? "恭喜你到達終點" : "請再接再厲");
    }

    @FXML
    public void onOk() {
        // 這裡寫返回選角或主選單
        SceneManager.switchTo("Room", ctrl -> { /* ... */ });
    }
}
