package com.game01;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;

public class Main extends Application {
    @Override
    public void start(Stage stage) throws Exception {
        SceneManager.init(stage);

        SceneManager.register("Room",       "/fxml/RoomScene.fxml");
        SceneManager.register("RoleSelect", "/fxml/RoleSelectScene.fxml");
        SceneManager.register("Game", "/fxml/GameScene.fxml");
        SceneManager.register("GameMulti", "/fxml/GameSceneMulti.fxml");
        SceneManager.register("End", "/fxml/End.fxml");


        stage.setTitle("多人合作遊戲");
        stage.setScene(new Scene(new Pane(), 800, 600));
        SceneManager.switchTo("Room");
        stage.show();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
