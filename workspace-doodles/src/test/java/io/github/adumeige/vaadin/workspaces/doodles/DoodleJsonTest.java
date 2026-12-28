package io.github.adumeige.vaadin.workspaces.doodles;

import io.github.adumeige.vaadin.workspaces.Point;
import io.github.adumeige.vaadin.workspaces.Rect;
import io.github.adumeige.vaadin.workspaces.layout.GridCell;
import io.github.adumeige.vaadin.workspaces.layout.GridLayout;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DoodleJsonTest {

    /** Two grid cells, ids 1 and 2, on a mutable grid layout. */
    private final GridLayout grid = new GridLayout(100, 50, 0);
    private final Map<Integer, GridCell> byId = Map.of(1, new GridCell(0, 0), 2, new GridCell(1, 0));
    private final DoodleJson.Resolver resolver = new DoodleJson.Resolver() {
        public Optional<Point> resolve(Object key, double fx, double fy) {
            return bounds(key).map(r -> new Point(r.x() + r.width() * fx, r.y() + r.height() * fy));
        }
        public Optional<Rect> bounds(Object key) {
            return byId.containsValue(key) ? Optional.of(grid.bounds((GridCell) key)) : Optional.empty();
        }
        public Optional<Integer> itemId(Object key) {
            return byId.entrySet().stream().filter(e -> e.getValue().equals(key)).map(Map.Entry::getKey).findFirst();
        }
        public Optional<Object> key(int itemId) { return Optional.ofNullable(byId.get(itemId)); }
    };
    private final DoodleJson json = new DoodleJson(resolver);

    @Test
    void itemAnchoredArrowResolvesAndFollowsRelayout() {
        Doodle.Arrow arrow = Doodle.arrow(Anchor.on(new GridCell(0, 0), 1, 0.5), Anchor.on(new GridCell(1, 0), 0, 0.5));
        ObjectNode o = json.toJson(arrow);
        assertEquals("arrow", o.get("type").stringValue());
        assertEquals(100, o.get("x1").doubleValue()); assertEquals(25, o.get("y1").doubleValue());
        assertEquals(100, o.get("x2").doubleValue());
        grid.setMargin(20);
        o = json.toJson(arrow);
        assertEquals(120, o.get("x2").doubleValue(), "the end follows the cell after relayout");
    }

    @Test
    void curvedClientArrowsKeepBendsThroughRestylingAndRelayout() {
        for (int bends : new int[]{1, 2}) {
            ObjectNode input = JsonNodeFactory.instance.objectNode();
            input.put("type", "arrow");
            input.set("from", point(50, 25, 1));
            input.set("to", point(150, 25, 2));
            input.put("bends", bends);
            grid.setMargin(0);
            Doodle.Arrow arrow = (Doodle.Arrow) json.fromClient(input, true).orElseThrow();
            assertEquals(bends, arrow.bends());
            arrow = arrow.withStyle(arrow.style().withRender(RenderMode.SKETCHY));
            grid.setMargin(20);
            ObjectNode output = json.toJson(arrow);
            assertEquals(bends, output.get("bends").doubleValue());
            assertEquals(50, output.get("x1").doubleValue());
            assertEquals(170, output.get("x2").doubleValue());
            assertEquals("SKETCHY", output.get("style").get("render").stringValue());
        }
    }

    @Test
    void arrowBendsDefaultToStraightAndValidateApiInput() {
        Anchor from = Anchor.at(0, 0), to = Anchor.at(100, 50);
        assertEquals(0, Doodle.arrow(from, to).bends());
        assertEquals(0, new Doodle.Arrow("old", DoodleStyle.DEFAULT, from, to).bends());
        assertEquals(1, Doodle.arrow(from, to, 1).bends());
        assertEquals(2, Doodle.arrow(from, to).withBends(2).bends());
        assertThrows(IllegalArgumentException.class, () -> Doodle.arrow(from, to, -1));
        assertThrows(IllegalArgumentException.class, () -> Doodle.arrow(from, to).withBends(3));

        ObjectNode input = JsonNodeFactory.instance.objectNode();
        input.put("type", "arrow");
        input.set("from", point(0, 0, null));
        input.set("to", point(100, 50, null));
        assertEquals(0, ((Doodle.Arrow) json.fromClient(input, false).orElseThrow()).bends());
        for (double invalid : new double[]{-1, 3, 1.5}) {
            input.put("bends", invalid);
            assertEquals(0, ((Doodle.Arrow) json.fromClient(input, false).orElseThrow()).bends());
        }
        input.put("bends", "invalid");
        assertEquals(0, ((Doodle.Arrow) json.fromClient(input, false).orElseThrow()).bends());
    }

    @Test
    void arrowEndsSurviveClientParsingRestylingAndRelayout() {
        for (ArrowEnd start : ArrowEnd.values()) for (ArrowEnd end : ArrowEnd.values()) {
            grid.setMargin(0);
            ObjectNode input = JsonNodeFactory.instance.objectNode();
            input.put("type", "arrow");
            input.set("from", point(50, 25, 1));
            input.set("to", point(150, 25, 2));
            input.put("startEnd", start.name());
            input.put("endEnd", end.name());
            Doodle.Arrow arrow = ((Doodle.Arrow) json.fromClient(input, true).orElseThrow())
                    .withBends(2).withStyle(DoodleStyle.DEFAULT.withRender(RenderMode.SKETCHY));
            assertEquals(start, arrow.startEnd());
            assertEquals(end, arrow.endEnd());
            grid.setMargin(20);
            ObjectNode output = json.toJson(arrow);
            assertEquals(start.name(), output.get("startEnd").stringValue());
            assertEquals(end.name(), output.get("endEnd").stringValue());
            assertEquals(2, output.get("bends").doubleValue());
            assertEquals(170, output.get("x2").doubleValue());
        }
    }

    @Test
    void arrowEndsHaveCompatibleDefaultsAndRejectNullApiValues() {
        Anchor from = Anchor.at(0, 0), to = Anchor.at(100, 50);
        Doodle.Arrow original = new Doodle.Arrow("old", DoodleStyle.DEFAULT, from, to);
        assertEquals(ArrowEnd.NONE, original.startEnd());
        assertEquals(ArrowEnd.ARROW, original.endEnd());
        Doodle.Arrow decorated = original.withBends(1).withEnds(ArrowEnd.CIRCLE_OPEN, ArrowEnd.DIAMOND_FILLED);
        assertEquals(original.id(), decorated.id());
        assertEquals(1, decorated.bends());
        assertEquals(ArrowEnd.CIRCLE_OPEN, decorated.startEnd());
        assertEquals(ArrowEnd.DIAMOND_FILLED, decorated.endEnd());
        assertThrows(NullPointerException.class, () -> original.withEnds(null, ArrowEnd.NONE));
        assertThrows(NullPointerException.class, () -> original.withEnds(ArrowEnd.NONE, null));

        ObjectNode input = JsonNodeFactory.instance.objectNode();
        input.put("type", "arrow");
        input.set("from", point(0, 0, null));
        input.set("to", point(100, 50, null));
        for (int variant = 0; variant < 3; variant++) {
            if (variant == 1) { input.put("startEnd", "unknown"); input.put("endEnd", "unknown"); }
            if (variant == 2) { input.put("startEnd", 1); input.putNull("endEnd"); }
            Doodle.Arrow parsed = (Doodle.Arrow) json.fromClient(input, false).orElseThrow();
            assertEquals(ArrowEnd.NONE, parsed.startEnd());
            assertEquals(ArrowEnd.ARROW, parsed.endEnd());
        }
    }

    @Test
    void unresolvableAnchorDropsTheDoodle() {
        Doodle d = Doodle.ellipse(Anchor.on(new GridCell(9, 9), 0.5, 0.5), 10, 10);
        assertNull(json.toJson(d));
        assertEquals(0, json.toJson(List.of(d)).size());
    }

    @Test
    void everyTypeSerialises() {
        List<Doodle> all = List.of(
                Doodle.ellipse(Anchor.at(1, 2), 3, 4),
                Doodle.highlight(Anchor.at(10, 10), Anchor.at(0, 0)),
                Doodle.arrow(Anchor.at(0, 0), Anchor.at(5, 5)),
                Doodle.stroke(List.of(Anchor.at(0, 0), Anchor.at(1, 1))),
                Doodle.marker(List.of(Anchor.at(0, 0), Anchor.at(1, 1))),
                Doodle.textHighlight(new GridCell(1, 0), List.of(new Rect(5, 5, 20, 10))),
                Doodle.text(Anchor.at(3, 3), "hi"),
                Doodle.note(Anchor.at(3, 3), 100, 60, "note"));
        ArrayNode arr = json.toJson(all);
        assertEquals(8, arr.size());
        JsonNode rect = arr.get(1);
        assertEquals(0, rect.get("x").doubleValue()); assertEquals(10, rect.get("w").doubleValue());
        JsonNode th = arr.get(5);
        assertEquals(105, th.get("rects").get(0).get("x").doubleValue(), "relative to the item's corner");
        assertEquals(0.35, th.get("style").get("opacity").doubleValue());
    }

    @Test
    void clientPointsOnItemsBecomeItemAnchors() {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        o.put("type", "arrow");
        o.set("from", point(50, 25, 1));
        o.set("to", point(150, 25, 2));
        Doodle d = json.fromClient(o, true).orElseThrow();
        Doodle.Arrow a = assertInstanceOf(Doodle.Arrow.class, d);
        Anchor.OnItem from = assertInstanceOf(Anchor.OnItem.class, a.from());
        assertEquals(new GridCell(0, 0), from.key());
        assertEquals(0.5, from.fx(), 1e-9);
        assertEquals(0.5, from.fy(), 1e-9);
        Anchor.OnItem to = assertInstanceOf(Anchor.OnItem.class, a.to());
        assertEquals(new GridCell(1, 0), to.key());

        Doodle plain = json.fromClient(o, false).orElseThrow();
        assertInstanceOf(Anchor.Absolute.class, ((Doodle.Arrow) plain).from());
    }

    @Test
    void clientPointsOffItemsStayAbsoluteAndUnknownIdsAreIgnored() {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        o.put("type", "stroke");
        ArrayNode pts = JsonNodeFactory.instance.arrayNode();
        pts.add(point(500, 500, null));
        pts.add(point(510, 510, 99));
        o.set("points", pts);
        Doodle.Stroke s = (Doodle.Stroke) json.fromClient(o, true).orElseThrow();
        assertTrue(s.points().stream().allMatch(a -> a instanceof Anchor.Absolute));
    }

    @Test
    void clientTextHighlightNeedsAKnownItem() {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        o.put("type", "textHighlight");
        o.put("itemId", 2);
        ArrayNode rects = JsonNodeFactory.instance.arrayNode();
        ObjectNode r = JsonNodeFactory.instance.objectNode(); r.put("x", 1); r.put("y", 2); r.put("w", 3); r.put("h", 4);
        rects.add(r);
        o.set("rects", rects);
        Doodle.TextHighlight th = (Doodle.TextHighlight) json.fromClient(o, true).orElseThrow();
        assertEquals(new GridCell(1, 0), th.itemKey());
        o.put("itemId", 42);
        assertTrue(json.fromClient(o, true).isEmpty());
    }

    @Test
    void renderModeFallsBackToLayerDefaultAndPerDoodleOverrideWins() {
        Doodle plain = Doodle.ellipse(Anchor.at(0, 0), 1, 1);
        Doodle sketchy = plain.withStyle(plain.style().withRender(RenderMode.SKETCHY));
        assertEquals("PLAIN", json.toJson(plain).get("style").get("render").stringValue());
        json.setDefaultRender(RenderMode.SKETCHY);
        assertEquals("SKETCHY", json.toJson(plain).get("style").get("render").stringValue());
        json.setDefaultRender(RenderMode.PLAIN);
        assertEquals("SKETCHY", json.toJson(sketchy).get("style").get("render").stringValue());
        ObjectNode st = JsonNodeFactory.instance.objectNode(); st.put("render", "SKETCHY");
        assertEquals(RenderMode.SKETCHY, DoodleJson.style(st).render());
    }

    @Test
    void unknownTypeIsIgnored() {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        o.put("type", "banana");
        assertTrue(json.fromClient(o, true).isEmpty());
    }

    private static ObjectNode point(double x, double y, Integer itemId) {
        ObjectNode p = JsonNodeFactory.instance.objectNode();
        p.put("x", x); p.put("y", y);
        if (itemId != null) p.put("itemId", itemId);
        return p;
    }
}
