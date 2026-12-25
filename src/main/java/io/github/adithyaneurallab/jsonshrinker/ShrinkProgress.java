package io.github.adithyaneurallab.jsonshrinker;

import java.time.Duration;
import java.util.Objects;

/**
 * Snapshot of shrinking progress passed to a {@link ShrinkProgressListener}.
 *
 * @param phase            current shrinking phase (e.g., {@code "start"}, {@code "object-fields"}, {@code "complete"})
 * @param originalSize     compact UTF-8 byte size of the initial JSON input
 * @param currentSize      compact UTF-8 byte size of the current best JSON input
 * @param originalNodeCount total JSON node count of the initial input
 * @param currentNodeCount total JSON node count of the current best input
 * @param evaluations      number of predicate evaluations performed so far (excluding cache hits)
 * @param cacheHits        number of duplicate candidates served from cache so far
 * @param acceptedShrinks  number of accepted shrinking improvements so far
 * @param elapsedTime      elapsed wall-clock time since shrinking began
 * @param currentBestJson  compact JSON text of the current smallest reproducing input
 */
public record ShrinkProgress(
        String phase,
        int originalSize,
        int currentSize,
        int originalNodeCount,
        int currentNodeCount,
        long evaluations,
        long cacheHits,
        long acceptedShrinks,
        Duration elapsedTime,
        String currentBestJson
) {
    public ShrinkProgress {
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(elapsedTime, "elapsedTime");
        Objects.requireNonNull(currentBestJson, "currentBestJson");
    }

    /**
     * Returns the percentage reduction in compact UTF-8 byte size achieved so far (0.0 to 100.0).
     */
    public double sizeReductionPercent() {
        if (originalSize <= 0) {
            return 0.0;
        }
        return ((double) (originalSize - currentSize) / originalSize) * 100.0;
    }
}
