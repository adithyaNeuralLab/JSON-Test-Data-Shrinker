package io.github.adithyaneurallab.jsonshrinker.internal;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.List;

/**
 * Immutable-safe navigation and replacement helpers for Jackson {@link JsonNode} trees.
 */
public final class JsonTreeNavigation {

    private JsonTreeNavigation() {
    }

    /**
     * Navigates from {@code root} along {@code path} and returns the target node, or {@code null}
     * if any segment along the path no longer exists.
     */
    public static JsonNode getAtPath(JsonNode root, JsonPath path) {
        JsonNode current = root;
        for (JsonPath.Segment segment : path.segments()) {
            if (current == null) {
                return null;
            }
            if (segment instanceof JsonPath.FieldSegment fs) {
                if (!current.isObject() || !current.has(fs.name())) {
                    return null;
                }
                current = current.get(fs.name());
            } else if (segment instanceof JsonPath.IndexSegment is) {
                if (!current.isArray() || is.index() >= current.size()) {
                    return null;
                }
                current = current.get(is.index());
            }
        }
        return current;
    }

    /**
     * Returns a new tree copied from {@code root} with the node at {@code path} replaced by {@code replacement}.
     * The original {@code root} is never mutated.
     */
    public static JsonNode replaceAtPath(JsonNode root, JsonPath path, JsonNode replacement) {
        if (path.isRoot()) {
            return replacement.deepCopy();
        }
        JsonNode rootCopy = root.deepCopy();
        List<JsonPath.Segment> segments = path.segments();
        JsonNode parent = rootCopy;
        for (int i = 0; i < segments.size() - 1; i++) {
            JsonPath.Segment seg = segments.get(i);
            if (seg instanceof JsonPath.FieldSegment fs) {
                parent = parent.get(fs.name());
            } else if (seg instanceof JsonPath.IndexSegment is) {
                parent = parent.get(is.index());
            }
            if (parent == null) {
                return null;
            }
        }
        JsonPath.Segment last = segments.get(segments.size() - 1);
        if (last instanceof JsonPath.FieldSegment fs && parent instanceof ObjectNode obj) {
            obj.set(fs.name(), replacement.deepCopy());
            return rootCopy;
        }
        if (last instanceof JsonPath.IndexSegment is && parent instanceof ArrayNode arr) {
            if (is.index() < arr.size()) {
                arr.set(is.index(), replacement.deepCopy());
                return rootCopy;
            }
        }
        return null;
    }
}
