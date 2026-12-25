package io.github.adithyaneurallab.jsonshrinker.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Immutable concrete path from the JSON root ({@code $}) to a specific node.
 */
public final class JsonPath {

    public static final JsonPath ROOT = new JsonPath(List.of());

    private final List<Segment> segments;

    private JsonPath(List<Segment> segments) {
        this.segments = List.copyOf(segments);
    }

    public List<Segment> segments() {
        return segments;
    }

    public int depth() {
        return segments.size();
    }

    public boolean isRoot() {
        return segments.isEmpty();
    }

    public JsonPath field(String fieldName) {
        Objects.requireNonNull(fieldName, "fieldName");
        List<Segment> next = new ArrayList<>(segments.size() + 1);
        next.addAll(segments);
        next.add(new FieldSegment(fieldName));
        return new JsonPath(next);
    }

    public JsonPath index(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("Array index must be non-negative: " + index);
        }
        List<Segment> next = new ArrayList<>(segments.size() + 1);
        next.addAll(segments);
        next.add(new IndexSegment(index));
        return new JsonPath(next);
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("$");
        for (Segment segment : segments) {
            if (segment instanceof FieldSegment fs) {
                if (isSimpleIdentifier(fs.name())) {
                    sb.append('.').append(fs.name());
                } else {
                    sb.append("['").append(fs.name().replace("\\", "\\\\").replace("'", "\\'")).append("']");
                }
            } else if (segment instanceof IndexSegment is) {
                sb.append('[').append(is.index()).append(']');
            }
        }
        return sb.toString();
    }

    private static boolean isSimpleIdentifier(String name) {
        if (name.isEmpty()) {
            return false;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '_'
                    || c == '-';
            if (!ok) {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof JsonPath other)) {
            return false;
        }
        return segments.equals(other.segments);
    }

    @Override
    public int hashCode() {
        return segments.hashCode();
    }

    public sealed interface Segment permits FieldSegment, IndexSegment {
    }

    public record FieldSegment(String name) implements Segment {
        public FieldSegment {
            Objects.requireNonNull(name, "name");
        }
    }

    public record IndexSegment(int index) implements Segment {
        public IndexSegment {
            if (index < 0) {
                throw new IllegalArgumentException("index must be >= 0");
            }
        }
    }
}
