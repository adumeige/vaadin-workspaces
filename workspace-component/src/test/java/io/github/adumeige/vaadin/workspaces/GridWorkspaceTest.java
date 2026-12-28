package io.github.adumeige.vaadin.workspaces;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.dom.DomEvent;
import com.vaadin.flow.internal.nodefeature.ElementListenerMap;
import io.github.adumeige.vaadin.workspaces.layout.GridCell;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GridWorkspaceTest {
    private final GridWorkspace grid = new GridWorkspace(100, 80).setCellMargin(10);
    private final ElementListenerMap listeners = grid.getElement().getNode().getFeature(ElementListenerMap.class);

    @Test
    void clientViewportUpdateChangesFocusAndStartingPointForNavigation() {
        grid.addCell(0, 0, new Div()).addCell(2, 1, new Div());
        List<GridCell> focused = new ArrayList<>();
        grid.addCellFocusedListener(event -> {
            assertTrue(event.isFromClient());
            focused.add(event.getCell());
        });

        listeners.fireEvent(new DomEvent(grid.getElement(), "workspace-view-changed", JsonMapper.shared().readTree("""
                {"event.detail.cx":270.5,"event.detail.cy":130,"event.detail.scale":0.75}
                """)));

        assertEquals(new ViewState(270.5, 130, 0.75), grid.getLastView().orElseThrow());
        assertEquals(List.of(new GridCell(2, 1)), focused);
        grid.moveLeft();
        assertEquals(new GridCell(1, 1), grid.getCurrentCell());
    }

    @Test
    void arrowKeyMovesOneCellUntilBindingIsRemoved() {
        grid.addCell(0, 0, new Div()).addCell(2, 0, new Div());
        var binding = grid.bindArrowKeys(grid);
        var data = JsonNodeFactory.instance.objectNode();
        // Simulate the browser reporting that the key filter matched.
        listeners.getExpressions("keydown").forEach(expression -> data.put(expression, true));
        data.put("event.key", "ArrowRight");
        var keydown = new DomEvent(grid.getElement(), "keydown", data);
        listeners.fireEvent(keydown);
        assertEquals(new GridCell(1, 0), grid.getCurrentCell());
        binding.remove();
        listeners.fireEvent(keydown);
        assertEquals(new GridCell(1, 0), grid.getCurrentCell());
    }
}
