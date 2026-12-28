package io.github.adumeige.vaadin.workspaces.doodles;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import io.github.adumeige.vaadin.workspaces.GridWorkspace;
import io.github.adumeige.vaadin.workspaces.layout.GridCell;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DoodleLayerTest {
    private final GridWorkspace grid = new GridWorkspace(100, 80);
    private final DoodleLayer<GridCell> layer = new DoodleLayer<>(grid);

    @Test
    void drawnMarkerFollowsCellOnRelayoutAndKeepsUnanchoredPointFixed() {
        grid.addCell(1, 0, new Div());
        int itemId = grid.itemId(new GridCell(1, 0)).orElseThrow();
        fire("doodle-drawn", """
                {"event.detail":{"id":"m","type":"marker","style":{"color":"blue","render":"SKETCHY"},
                 "points":[{"x":125,"y":40,"itemId":%d},{"x":20,"y":10}]}}
                """.formatted(itemId));

        var marker = assertInstanceOf(Doodle.Marker.class, layer.get("m").orElseThrow());
        assertEquals(DoodleStyle.MARKER.withColor("blue").withRender(RenderMode.SKETCHY), marker.style());
        assertEquals(List.of(new Anchor.OnItem(new GridCell(1, 0), 0.25, 0.5),
                new Anchor.Absolute(20, 10)), marker.points());

        grid.setCellSize(200, 100);
        var points = pushedDoodles().get(0).get("points");
        assertEquals(250, points.get(0).get("x").doubleValue());
        assertEquals(50, points.get(0).get("y").doubleValue());
        assertEquals(20, points.get(1).get("x").doubleValue());
        assertEquals(10, points.get(1).get("y").doubleValue());
    }

    @Test
    void clientToolDrawClickAndEraseEventsUpdateModelAndHistory() {
        List<String> events = new ArrayList<>();
        layer.addToolChangedListener(e -> events.add("tool " + e.getTool() + " " + e.isFromClient()));
        layer.addDoodleAddedListener(e -> events.add("add " + e.getDoodle().id() + " " + e.isFromClient()));
        layer.addDoodleClickedListener(e -> events.add("click " + e.getDoodle().id()));
        layer.addDoodleRemovedListener(e -> events.add("remove " + e.getDoodle().id() + " " + e.isFromClient()));

        fire("doodle-tool-changed", "{\"event.detail.tool\":\"TEXT\"}");
        assertEquals(DoodleTool.TEXT, layer.getTool());
        fire("doodle-drawn", """
                {"event.detail":{"type":"text","id":"a","text":"Hello","at":{"x":1,"y":2}}}
                """);
        fire("doodle-clicked", "{\"event.detail.id\":\"a\"}");
        fire("doodle-erased", "{\"event.detail.id\":\"a\"}");

        assertEquals(List.of("tool TEXT true", "add a true", "click a", "remove a true"), events);
        assertTrue(layer.doodles().isEmpty());
        assertTrue(layer.undo().isEmpty());
        assertEquals(0, pushedDoodles().size());
    }

    private void fire(String type, String payload) {
        var element = layer.getElement();
        var event = new DomEvent(element, type, JsonMapper.shared().readTree(payload));
        element.getNode().getFeature(ElementListenerMap.class).fireEvent(event);
    }

    private ArrayNode pushedDoodles() {
        return (ArrayNode) layer.getElement().getPropertyRaw("doodles");
    }
}
