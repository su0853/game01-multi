module game01 {
    // JavaFX
    requires javafx.controls;
    requires javafx.fxml;

    // WebSocket & 日志
    requires org.java_websocket;
    requires org.slf4j;

    // JSON 序列化
    requires com.google.gson;
	requires javafx.graphics;

    exports com.game01.controller to javafx.fxml;
    exports com.game01.map to javafx.fxml;    // <== 必加這一行！
    exports com.game01.character to javafx.fxml;
    exports com.game01.platform to javafx.fxml;

    // 下面这些 opens 是让 FXML Loader 及 Gson 能通过反射访问你的包
    opens com.game01 to javafx.graphics, javafx.fxml;
    opens com.game01.controller to javafx.fxml, com.google.gson;
    opens com.game01.network    to com.google.gson;


    //opens com.game01.controller to javafx.fxml;
    opens com.game01.map to javafx.fxml;      // <== 若有 @FXML 私有欄位, 也建議加
    //opens com.game01.map        to javafx.fxml;
    //opens com.game01.platform   to javafx.fxml;
}
