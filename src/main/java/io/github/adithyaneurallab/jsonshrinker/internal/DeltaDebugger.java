package io.github.adithyaneurallab.jsonshrinker.internal;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Deterministic implementation of the {@code ddmin} delta debugging minimization algorithm.
 * <p>
 * Tests large chunk removals first (including emptying the entire removable list), then
 * progressively increases granularity down to single-item removals.
 */
public final class DeltaDebugger {

    private DeltaDebugger() {
    }

    /**
     * Minimizes a list of removable items while {@code tryKeepSubset} continues to return {@code true}.
     *
     * @param items           initial list of removable items in deterministic order
     * @param tryKeepSubset   tests keeping only the provided subset of items; returns {@code true} if accepted
     * @param budgetExhausted supplier returning {@code true} when shrinking must stop early
     * @param <T>             item type (e.g., field name, array index, code point index)
     * @return the minimal subset of items retained
     */
    public static <T> List<T> minimize(
            List<T> items,
            Predicate<List<T>> tryKeepSubset,
            BooleanSupplier budgetExhausted
    ) {
        if (items.isEmpty() || budgetExhausted.getAsBoolean()) {
            return items;
        }

        // Fast path: try removing all removable items at once.
        if (tryKeepSubset.test(List.of())) {
            return List.of();
        }
        if (items.size() == 1 || budgetExhausted.getAsBoolean()) {
            return items;
        }

        List<T> current = new ArrayList<>(items);
        int granularity = 2;

        while (current.size() >= 2 && !budgetExhausted.getAsBoolean()) {
            int n = Math.min(granularity, current.size());
            List<List<T>> chunks = partition(current, n);
            boolean reduced = false;

            // Phase 1: Try keeping only a single chunk (removes (n-1)/n of items at once).
            for (List<T> chunk : chunks) {
                if (budgetExhausted.getAsBoolean()) {
                    return current;
                }
                if (tryKeepSubset.test(chunk)) {
                    current = new ArrayList<>(chunk);
                    granularity = 2;
                    reduced = true;
                    break;
                }
            }

            // Phase 2: Try removing one chunk at a time (skip when n == 2 since complements equal single chunks).
            if (!reduced && n > 2) {
                for (int i = 0; i < chunks.size(); i++) {
                    if (budgetExhausted.getAsBoolean()) {
                        return current;
                    }
                    List<T> complement = buildComplement(chunks, i, current.size() - chunks.get(i).size());
                    if (tryKeepSubset.test(complement)) {
                        current = complement;
                        granularity = Math.max(n - 1, 2);
                        reduced = true;
                        break;
                    }
                }
            }

            // Phase 3: Increase granularity until single-element removals have been tested.
            if (!reduced) {
                if (n >= current.size()) {
                    break;
                }
                granularity = Math.min(current.size(), n * 2);
            }
        }

        return current;
    }

    private static <T> List<List<T>> partition(List<T> items, int numChunks) {
        List<List<T>> chunks = new ArrayList<>(numChunks);
        int size = items.size();
        int base = size / numChunks;
        int remainder = size % numChunks;
        int offset = 0;
        for (int i = 0; i < numChunks; i++) {
            int chunkLen = base + (i < remainder ? 1 : 0);
            chunks.add(items.subList(offset, offset + chunkLen));
            offset += chunkLen;
        }
        return chunks;
    }

    private static <T> List<T> buildComplement(List<List<T>> chunks, int excludedIndex, int expectedSize) {
        List<T> complement = new ArrayList<>(expectedSize);
        for (int i = 0; i < chunks.size(); i++) {
            if (i != excludedIndex) {
                complement.addAll(chunks.get(i));
            }
        }
        return complement;
    }
}
