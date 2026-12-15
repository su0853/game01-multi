package com.game01.map;

import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.layout.AnchorPane;
import javafx.scene.shape.Rectangle;
import java.util.ArrayList;
import java.util.List;

import com.game01.platform.BasePlatform;
import com.game01.platform.NormalPlatform;

public class MapController {
    @FXML private AnchorPane mapPane;
    @FXML private Rectangle startPoint;
    @FXML public Rectangle endPoint;



    public double getStartX() { return startPoint.getLayoutX(); }
    public double getStartY() { return startPoint.getLayoutY(); }

    public List<BasePlatform> loadPlatforms() {
        List<BasePlatform> list = new ArrayList<>();
        for (Node node : mapPane.getChildren()) {
            if (node instanceof Rectangle rect) {
                String id = rect.getId();
                if (id == null || id.equals("startPoint") || id.equals("endPoint")) continue;

                double x = rect.getLayoutX(),
                       y = rect.getLayoutY(),
                       w = rect.getWidth(),
                       h = rect.getHeight();

                BasePlatform plat;
                //if (id.startsWith("spring"))  plat = new SpringPlatform(x, y, w, h);
                //else if (id.startsWith("ice")) plat = new IcePlatform(x, y, w, h);
                //else if (id.startsWith("mud")) plat = new MudPlatform(x, y, w, h);
                /*else*///先簡化設計                          
                plat = new NormalPlatform(x, y, w, h);

                list.add(plat);
            }
        }
        return list;
    }
}
