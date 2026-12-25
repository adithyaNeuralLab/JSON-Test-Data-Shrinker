package io.github.adithyaneurallab.jsonshrinker.internal;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Parses and enforces protected JSONPath expressions such as {@code $.id}, {@code $.user.role},
 * {@code $['weird.key']}, {@code $.items[0]}, {@code $.items[*]}, and {@code $.items[*].id}.
 */
public final class PathProtector {

    private final List<List<PatternSegment>> patterns;

    public PathProtector(Collection<String> pathExpressions) {
        Objects.requireNonNull(pathExpressions, "pathExpressions");
        List<List<PatternSegment>> parsed = new ArrayList<>(pathExpressions.size());
        for (String expr : pathExpressions) {
            parsed.add(parseExpression(expr));
        }
        this.patterns = List.copyOf(parsed);
    }

    public boolean hasProtectedPaths() {
        return !patterns.isEmpty();
    }

    /**
     * Returns {@code true} if {@code path} itself or any ancestor of {@code path} matches a protected pattern.
     * Protected subtrees must not be modified or deleted.
     */
    public boolean isProtected(JsonPath path) {
        List<JsonPath.Segment> segs = path.segments();
        for (List<PatternSegment> pattern : patterns) {
            if (pattern.size() <= segs.size() && matchesPrefix(pattern, segs, pattern.size())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} if a protected pattern targets a strict descendant of {@code path}.
     */
    public boolean hasProtectedDescendant(JsonPath path) {
        List<JsonPath.Segment> segs = path.segments();
        for (List<PatternSegment> pattern : patterns) {
            if (pattern.size() > segs.size() && matchesPrefix(pattern, segs, segs.size())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns {@code true} if the node at {@code path} may be deleted, emptied, or replaced with another value.
     */
    public boolean canDeleteOrReplaceNode(JsonPath path) {
        return !isProtected(path) && !hasProtectedDescendant(path);
    }

    /**
     * Returns {@code true} if the element at {@code index} in the array at {@code arrayPath} may be deleted.
     * <p>
     * Prevents deletion when:
     * <ul>
     *   <li>The array itself or the element at {@code index} is protected.</li>
     *   <li>A protected path uses a concrete index {@code k >= index} on this array (deleting {@code index}
     *       would shift element {@code k} to {@code k - 1}).</li>
     *   <li>A protected path ends with a wildcard element {@code [*]} directly on this array.</li>
     * </ul>
     * Allows deleting array elements when a pattern only protects a nested field of surviving elements
     * (e.g., {@code $.items[*].id}).
     */
    public boolean canDeleteArrayElement(JsonPath arrayPath, int index) {
        if (isProtected(arrayPath)) {
            return false;
        }
        JsonPath elementPath = arrayPath.index(index);
        if (isProtected(elementPath)) {
            return false;
        }
        List<JsonPath.Segment> arraySegs = arrayPath.segments();
        for (List<PatternSegment> pattern : patterns) {
            if (pattern.size() > arraySegs.size() && matchesPrefix(pattern, arraySegs, arraySegs.size())) {
                PatternSegment next = pattern.get(arraySegs.size());
                if (next instanceof ExactIndex ei && ei.index() >= index) {
                    return false;
                }
                if (next instanceof WildcardIndex && pattern.size() == arraySegs.size() + 1) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean matchesPrefix(
            List<PatternSegment> pattern,
            List<JsonPath.Segment> concrete,
            int length
    ) {
        for (int i = 0; i < length; i++) {
            if (!pattern.get(i).matches(concrete.get(i))) {
                return false;
            }
        }
        return true;
    }

    static List<PatternSegment> parseExpression(String raw) {
        if (raw == null) {
            throw new IllegalArgumentException("Protected path must not be null");
        }
        String expr = raw.trim();
        if (expr.isEmpty() || expr.charAt(0) != '$') {
            throw new IllegalArgumentException(
                    "Invalid protected JSON path '" + raw + "': path must start with '$'");
        }
        List<PatternSegment> segments = new ArrayList<>();
        int i = 1;
        int len = expr.length();
        while (i < len) {
            char c = expr.charAt(i);
            if (c == '.') {
                i++;
                if (i >= len) {
                    throw new IllegalArgumentException(
                            "Invalid protected JSON path '" + raw + "': trailing '.'");
                }
                if (expr.charAt(i) == '*') {
                    segments.add(WildcardField.INSTANCE);
                    i++;
                } else {
                    int start = i;
                    while (i < len && expr.charAt(i) != '.' && expr.charAt(i) != '[') {
                        i++;
                    }
                    if (i == start) {
                        throw new IllegalArgumentException(
                                "Invalid protected JSON path '" + raw + "': empty field name at position " + start);
                    }
                    segments.add(new ExactField(expr.substring(start, i)));
                }
            } else if (c == '[') {
                i++;
                if (i >= len) {
                    throw new IllegalArgumentException(
                            "Invalid protected JSON path '" + raw + "': unclosed '['");
                }
                char next = expr.charAt(i);
                if (next == '\'' || next == '"') {
                    char quote = next;
                    i++;
                    StringBuilder field = new StringBuilder();
                    boolean closed = false;
                    while (i < len) {
                        char ch = expr.charAt(i);
                        if (ch == '\\' && i + 1 < len) {
                            field.append(expr.charAt(i + 1));
                            i += 2;
                        } else if (ch == quote) {
                            i++;
                            closed = true;
                            break;
                        } else {
                            field.append(ch);
                            i++;
                        }
                    }
                    if (!closed || i >= len || expr.charAt(i) != ']') {
                        throw new IllegalArgumentException(
                                "Invalid protected JSON path '" + raw + "': malformed quoted field bracket");
                    }
                    i++; // consume ']'
                    segments.add(new ExactField(field.toString()));
                } else {
                    int close = expr.indexOf(']', i);
                    if (close < 0) {
                        throw new IllegalArgumentException(
                                "Invalid protected JSON path '" + raw + "': missing ']'");
                    }
                    String inside = expr.substring(i, close).trim();
                    if ("*".equals(inside)) {
                        segments.add(WildcardIndex.INSTANCE);
                    } else {
                        try {
                            int idx = Integer.parseInt(inside);
                            if (idx < 0) {
                                throw new IllegalArgumentException(
                                        "Invalid protected JSON path '" + raw + "': negative index " + idx);
                            }
                            segments.add(new ExactIndex(idx));
                        } catch (NumberFormatException e) {
                            throw new IllegalArgumentException(
                                    "Invalid protected JSON path '" + raw + "': invalid array index '" + inside + "'",
                                    e);
                        }
                    }
                    i = close + 1;
                }
            } else {
                throw new IllegalArgumentException(
                        "Invalid protected JSON path '" + raw + "': unexpected character '" + c + "' at position " + i);
            }
        }
        return List.copyOf(segments);
    }

    private sealed interface PatternSegment permits ExactField, WildcardField, ExactIndex, WildcardIndex {
        boolean matches(JsonPath.Segment segment);
    }

    private record ExactField(String name) implements PatternSegment {
        @Override
        public boolean matches(JsonPath.Segment segment) {
            return segment instanceof JsonPath.FieldSegment fs && name.equals(fs.name());
        }
    }

    private enum WildcardField implements PatternSegment {
        INSTANCE;

        @Override
        public boolean matches(JsonPath.Segment segment) {
            return segment instanceof JsonPath.FieldSegment;
        }
    }

    private record ExactIndex(int index) implements PatternSegment {
        @Override
        public boolean matches(JsonPath.Segment segment) {
            return segment instanceof JsonPath.IndexSegment is && index == is.index();
        }
    }

    private enum WildcardIndex implements PatternSegment {
        INSTANCE;

        @Override
        public boolean matches(JsonPath.Segment segment) {
            return segment instanceof JsonPath.IndexSegment;
        }
    }
}
