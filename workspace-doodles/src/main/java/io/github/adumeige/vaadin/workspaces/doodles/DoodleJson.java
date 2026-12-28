package io.github.adumeige.vaadin.workspaces.doodles;

import io.github.adumeige.vaadin.workspaces.Point;
import io.github.adumeige.vaadin.workspaces.Rect;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Converts doodles to the client's flat JSON (anchors resolved to absolute numbers) and parses
 * client-drawn shapes back into doodles, anchoring them to items when asked.
 * Pure; the environment is abstracted by {@link Resolver} so this is unit-testable.
 */
public final class DoodleJson {

    /** What the codec needs to know about the workspace. */
    public interface Resolver {
        Optional<Point> resolve(Object key, double fx, double fy);
        Optional<Rect> bounds(Object key);
        Optional<Integer> itemId(Object key);
        Optional<Object> key(int itemId);
    }

    private final Resolver resolver;
    private RenderMode defaultRender = RenderMode.PLAIN;

    public DoodleJson(Resolver resolver) {
        this.resolver = resolver;
    }

    /** Render mode substituted for {@link RenderMode#DEFAULT} when serialising. */
    public void setDefaultRender(RenderMode mode) {
        this.defaultRender = mode == null || mode == RenderMode.DEFAULT ? RenderMode.PLAIN : mode;
    }

    // ── To client ────────────────────────────────────────────────────────

    public ArrayNode toJson(List<Doodle> doodles) {
        ArrayNode arr = JsonNodeFactory.instance.arrayNode();
        for (Doodle d : doodles) {
            ObjectNode o = toJson(d);
            if (o != null) arr.add(o);
        }
        return arr;
    }

    /** Null when an anchor cannot be resolved (its item is gone). */
    public ObjectNode toJson(Doodle d) {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        o.put("id", d.id());
        o.set("style", style(d.style(), defaultRender));
        try {
            if (d instanceof Doodle.Ellipse e) {
                o.put("type", "ellipse");
                Point c = point(e.center());
                o.put("cx", c.x()); o.put("cy", c.y()); o.put("rx", e.rx()); o.put("ry", e.ry());
            } else if (d instanceof Doodle.HighlightRect r) {
                o.put("type", "rect");
                corners(o, point(r.from()), point(r.to()));
            } else if (d instanceof Doodle.Arrow a) {
                o.put("type", "arrow");
                Point f = point(a.from()), t = point(a.to());
                o.put("x1", f.x()); o.put("y1", f.y()); o.put("x2", t.x()); o.put("y2", t.y());
                o.put("bends", a.bends());
                o.put("startEnd", a.startEnd().name());
                o.put("endEnd", a.endEnd().name());
            } else if (d instanceof Doodle.Stroke s) {
                o.put("type", "stroke"); o.set("points", points(s.points()));
            } else if (d instanceof Doodle.Marker m) {
                o.put("type", "marker"); o.set("points", points(m.points()));
            } else if (d instanceof Doodle.TextHighlight th) {
                o.put("type", "textHighlight");
                Rect item = resolver.bounds(th.itemKey()).orElseThrow(Unresolved::new);
                ArrayNode rects = o.putArray("rects");
                for (Rect r : th.rects()) {
                    ObjectNode ro = rects.addObject();
                    ro.put("x", item.x() + r.x()); ro.put("y", item.y() + r.y());
                    ro.put("w", r.width()); ro.put("h", r.height());
                }
            } else if (d instanceof Doodle.Text t) {
                o.put("type", "text");
                Point p = point(t.at());
                o.put("x", p.x()); o.put("y", p.y()); o.put("text", t.text());
            } else if (d instanceof Doodle.Note n) {
                o.put("type", "note");
                Point p = point(n.at());
                o.put("x", p.x()); o.put("y", p.y()); o.put("w", n.width()); o.put("h", n.height()); o.put("text", n.text());
            }
        } catch (Unresolved u) {
            return null;
        }
        return o;
    }

    private static final class Unresolved extends RuntimeException {}

    private Point point(Anchor a) {
        if (a instanceof Anchor.Absolute abs) return new Point(abs.x(), abs.y());
        Anchor.OnItem on = (Anchor.OnItem) a;
        return resolver.resolve(on.key(), on.fx(), on.fy()).orElseThrow(Unresolved::new);
    }

    private ArrayNode points(List<Anchor> anchors) {
        ArrayNode arr = JsonNodeFactory.instance.arrayNode();
        for (Anchor a : anchors) {
            Point p = point(a);
            ObjectNode po = arr.addObject();
            po.put("x", p.x()); po.put("y", p.y());
        }
        return arr;
    }

    private static void corners(ObjectNode o, Point a, Point b) {
        o.put("x", Math.min(a.x(), b.x())); o.put("y", Math.min(a.y(), b.y()));
        o.put("w", Math.abs(b.x() - a.x())); o.put("h", Math.abs(b.y() - a.y()));
    }

    public static ObjectNode style(DoodleStyle s) {
        return style(s, RenderMode.DEFAULT);
    }

    /** Serialise a style; a {@code DEFAULT} render mode is replaced by {@code fallback}. */
    public static ObjectNode style(DoodleStyle s, RenderMode fallback) {
        ObjectNode o = JsonNodeFactory.instance.objectNode();
        o.put("color", s.color()); o.put("width", s.strokeWidth()); o.put("opacity", s.opacity()); o.put("dashed", s.dashed());
        RenderMode r = s.render() == null || s.render() == RenderMode.DEFAULT ? fallback : s.render();
        o.put("render", r.name());
        return o;
    }

    public static DoodleStyle style(JsonNode o) {
        RenderMode render = RenderMode.DEFAULT;
        if (o.path("render").isString()) {
            try { render = RenderMode.valueOf(o.get("render").stringValue()); } catch (IllegalArgumentException ignored) { }
        }
        return new DoodleStyle(
                o.path("color").stringValue(DoodleStyle.DEFAULT.color()),
                o.path("width").doubleValue(DoodleStyle.DEFAULT.strokeWidth()),
                o.path("opacity").doubleValue(DoodleStyle.DEFAULT.opacity()),
                o.path("dashed").booleanValue(DoodleStyle.DEFAULT.dashed()),
                render);
    }

    // ── From client ──────────────────────────────────────────────────────

    /**
     * Parse a client-drawn shape. Points carry absolute coordinates and optionally the id of the
     * item under them; with {@code anchorToItems} such points become {@link Anchor.OnItem}.
     */
    public Optional<Doodle> fromClient(JsonNode o, boolean anchorToItems) {
        String type = o.get("type").stringValue();
        String id = o.has("id") ? o.get("id").stringValue() : Doodle.newId();
        DoodleStyle style = o.has("style") ? style(o.get("style")) : DoodleStyle.DEFAULT;
        return Optional.ofNullable(switch (type) {
            case "ellipse" -> new Doodle.Ellipse(id, style, anchor(o.get("center"), anchorToItems),
                    o.get("rx").doubleValue(), o.get("ry").doubleValue());
            case "rect" -> new Doodle.HighlightRect(id, style,
                    anchor(o.get("from"), anchorToItems), anchor(o.get("to"), anchorToItems));
            case "arrow" -> new Doodle.Arrow(id, style,
                    anchor(o.get("from"), anchorToItems), anchor(o.get("to"), anchorToItems),
                    arrowBends(o), arrowEnd(o, "startEnd", ArrowEnd.NONE), arrowEnd(o, "endEnd", ArrowEnd.ARROW));
            case "stroke" -> new Doodle.Stroke(id, style, anchors(o.get("points"), anchorToItems));
            case "marker" -> new Doodle.Marker(id, style, anchors(o.get("points"), anchorToItems));
            case "textHighlight" -> textHighlight(id, style, o);
            case "text" -> new Doodle.Text(id, style, anchor(o.get("at"), anchorToItems), o.get("text").stringValue());
            case "note" -> new Doodle.Note(id, style, anchor(o.get("at"), anchorToItems),
                    o.get("w").doubleValue(), o.get("h").doubleValue(), o.get("text").stringValue());
            default -> null;
        });
    }

    private static int arrowBends(JsonNode o) {
        if (!o.path("bends").isNumber()) return 0;
        double bends = o.get("bends").doubleValue();
        return bends == 1 || bends == 2 ? (int) bends : 0;
    }

    private static ArrowEnd arrowEnd(JsonNode o, String key, ArrowEnd fallback) {
        if (o.path(key).isString()) {
            try { return ArrowEnd.valueOf(o.get(key).stringValue()); } catch (IllegalArgumentException ignored) { }
        }
        return fallback;
    }

    private Doodle textHighlight(String id, DoodleStyle style, JsonNode o) {
        Object key = resolver.key(o.get("itemId").intValue()).orElse(null);
        if (key == null) return null;
        List<Rect> rects = new ArrayList<>();
        for (JsonNode r : o.get("rects")) {
            rects.add(new Rect(r.get("x").doubleValue(), r.get("y").doubleValue(),
                    r.get("w").doubleValue(), r.get("h").doubleValue()));
        }
        return new Doodle.TextHighlight(id, style, key, rects);
    }

    private List<Anchor> anchors(JsonNode arr, boolean anchorToItems) {
        List<Anchor> list = new ArrayList<>();
        for (JsonNode point : arr) list.add(anchor(point, anchorToItems));
        return list;
    }

    private Anchor anchor(JsonNode p, boolean anchorToItems) {
        double x = p.get("x").doubleValue(), y = p.get("y").doubleValue();
        if (anchorToItems && p.path("itemId").isNumber()) {
            Optional<Object> key = resolver.key(p.get("itemId").intValue());
            if (key.isPresent()) {
                Optional<Rect> b = resolver.bounds(key.get());
                if (b.isPresent() && b.get().width() > 0 && b.get().height() > 0) {
                    Rect r = b.get();
                    return new Anchor.OnItem(key.get(), (x - r.x()) / r.width(), (y - r.y()) / r.height());
                }
            }
        }
        return new Anchor.Absolute(x, y);
    }

}
