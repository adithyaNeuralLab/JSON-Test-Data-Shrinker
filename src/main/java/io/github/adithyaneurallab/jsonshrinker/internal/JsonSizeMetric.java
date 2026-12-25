package io.github.adithyaneurallab.jsonshrinker.internal;

import com.fasterxml.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/**
 * Strict total ordering metric for comparing JSON candidates to guarantee monotonic shrinking progress
 * and termination without cycles.
 */
public final class JsonSizeMetric {

    private JsonSizeMetric() {
    }

    /**
     * Computes the UTF-8 byte length of a JSON string.
     */
    public static int utf8ByteLength(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * Counts the total number of nodes in a Jackson {@link JsonNode} tree.
     */
    public static int nodeCount(JsonNode node) {
        if (node == null) {
            return 0;
        }
        int count = 1;
        if (node.isContainerNode()) {
            Iterator<JsonNode> elements = node.elements();
            while (elements.hasNext()) {
                count += nodeCount(elements.next());
            }
        }
        return count;
    }

    /**
     * Returns {@code true} if {@code candidate} is strictly smaller/simpler than {@code currentBest}.
     * <p>
     * Comparison order:
     * <ol>
     *   <li>Smaller compact UTF-8 byte length.</li>
     *   <li>Fewer total JSON tree nodes.</li>
     *   <li>Lexicographically smaller compact JSON string (e.g., {@code 0 < 9}, {@code "a" < "z"}, {@code null < true}).</li>
     * </ol>
     */
    public static boolean isStrictlyBetter(
            int candidateBytes,
            int candidateNodes,
            String candidateCompact,
            int bestBytes,
            int bestNodes,
            String bestCompact
    ) {
        if (candidateBytes != bestBytes) {
            return candidateBytes < bestBytes;
        }
        if (candidateNodes != bestNodes) {
            return candidateNodes < bestNodes;
        }
        return candidateCompact.compareTo(bestCompact) < 0;
    }
}
