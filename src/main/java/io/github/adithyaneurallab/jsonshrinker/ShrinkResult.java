package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.Objects;

/**
 * Immutable result returned by {@link JsonShrinker}.
 * <p>
 * Reports the minimized JSON along with size metrics, evaluation counts, elapsed time, and
 * whether shrinking terminated at a local minimum (with respect to the configured strategies)
 * or exhausted a configured budget.
 */
public final class ShrinkResult {

    private final String originalJson;
    private final String minimizedJson;
    private final String minimizedCompactJson;
    private final String minimizedPrettyJson;
    private final JsonNode minimizedNode;
    private final int originalSize;
    private final int finalSize;
    private final int originalCompactSize;
    private final int finalCompactSize;
    private final int originalNodeCount;
    private final int finalNodeCount;
    private final long evaluations;
    private final long cacheHits;
    private final long acceptedShrinks;
    private final long unrelatedFailures;
    private final long timeouts;
    private final long constraintViolations;
    private final Duration elapsedTime;
    private final StopReason stopReason;

    public ShrinkResult(
            String originalJson,
            String minimizedJson,
            String minimizedCompactJson,
            String minimizedPrettyJson,
            JsonNode minimizedNode,
            int originalSize,
            int finalSize,
            int originalCompactSize,
            int finalCompactSize,
            int originalNodeCount,
            int finalNodeCount,
            long evaluations,
            long cacheHits,
            long acceptedShrinks,
            long unrelatedFailures,
            long timeouts,
            long constraintViolations,
            Duration elapsedTime,
            StopReason stopReason
    ) {
        this.originalJson = Objects.requireNonNull(originalJson, "originalJson");
        this.minimizedJson = Objects.requireNonNull(minimizedJson, "minimizedJson");
        this.minimizedCompactJson = Objects.requireNonNull(minimizedCompactJson, "minimizedCompactJson");
        this.minimizedPrettyJson = Objects.requireNonNull(minimizedPrettyJson, "minimizedPrettyJson");
        this.minimizedNode = Objects.requireNonNull(minimizedNode, "minimizedNode").deepCopy();
        this.originalSize = originalSize;
        this.finalSize = finalSize;
        this.originalCompactSize = originalCompactSize;
        this.finalCompactSize = finalCompactSize;
        this.originalNodeCount = originalNodeCount;
        this.finalNodeCount = finalNodeCount;
        this.evaluations = evaluations;
        this.cacheHits = cacheHits;
        this.acceptedShrinks = acceptedShrinks;
        this.unrelatedFailures = unrelatedFailures;
        this.timeouts = timeouts;
        this.constraintViolations = constraintViolations;
        this.elapsedTime = Objects.requireNonNull(elapsedTime, "elapsedTime");
        this.stopReason = Objects.requireNonNull(stopReason, "stopReason");
    }

    /**
     * Returns the original input JSON string.
     */
    public String getOriginalJson() {
        return originalJson;
    }

    /**
     * Returns the minimized JSON string (pretty-printed if {@link ShrinkConfig#isPrettyPrintResult()} is {@code true},
     * compact otherwise).
     */
    public String getMinimizedJson() {
        return minimizedJson;
    }

    /**
     * Returns the minimized JSON in compact canonical form.
     */
    public String getMinimizedCompactJson() {
        return minimizedCompactJson;
    }

    /**
     * Returns the minimized JSON formatted with indentation for human inspection.
     */
    public String getMinimizedPrettyJson() {
        return minimizedPrettyJson;
    }

    /**
     * Returns a defensive deep copy of the minimized Jackson {@link JsonNode}.
     */
    public JsonNode getMinimizedNode() {
        return minimizedNode.deepCopy();
    }

    /**
     * Returns the UTF-8 byte length of {@link #getOriginalJson()}.
     */
    public int getOriginalSize() {
        return originalSize;
    }

    /**
     * Returns the UTF-8 byte length of {@link #getMinimizedJson()}.
     */
    public int getFinalSize() {
        return finalSize;
    }

    /**
     * Returns the UTF-8 byte length of the original input in compact JSON form.
     */
    public int getOriginalCompactSize() {
        return originalCompactSize;
    }

    /**
     * Returns the UTF-8 byte length of the minimized JSON in compact form.
     */
    public int getFinalCompactSize() {
        return finalCompactSize;
    }

    /**
     * Returns the total number of JSON tree nodes in the original input.
     */
    public int getOriginalNodeCount() {
        return originalNodeCount;
    }

    /**
     * Returns the total number of JSON tree nodes in the minimized output.
     */
    public int getFinalNodeCount() {
        return finalNodeCount;
    }

    /**
     * Returns the total number of predicate/test evaluations executed (excluding cache hits).
     */
    public long getEvaluations() {
        return evaluations;
    }

    /**
     * Returns the number of duplicate candidates served from the evaluation cache.
     */
    public long getCacheHits() {
        return cacheHits;
    }

    /**
     * Returns the number of candidate reductions accepted during shrinking.
     */
    public long getAcceptedShrinks() {
        return acceptedShrinks;
    }

    /**
     * Returns the number of candidate evaluations that threw an unrelated exception.
     */
    public long getUnrelatedFailures() {
        return unrelatedFailures;
    }

    /**
     * Returns the number of candidate evaluations that exceeded the per-evaluation timeout.
     */
    public long getTimeouts() {
        return timeouts;
    }

    /**
     * Returns the number of generated candidates rejected due to user constraints or protected paths.
     */
    public long getConstraintViolations() {
        return constraintViolations;
    }

    /**
     * Returns the total elapsed wall-clock time spent shrinking.
     */
    public Duration getElapsedTime() {
        return elapsedTime;
    }

    /**
     * Returns why shrinking stopped.
     */
    public StopReason getStopReason() {
        return stopReason;
    }

    /**
     * Returns {@code true} if shrinking stopped because no configured transformation could shrink further
     * (a local minimum under the configured strategies, not a proven global minimum).
     */
    public boolean isReachedLocalMinimum() {
        return stopReason == StopReason.LOCAL_MINIMUM;
    }

    /**
     * Returns {@code true} if shrinking stopped because either the evaluation budget or time budget was exhausted.
     */
    public boolean isExhaustedBudget() {
        return stopReason == StopReason.EVALUATION_BUDGET_EXHAUSTED
                || stopReason == StopReason.TIME_BUDGET_EXHAUSTED;
    }

    /**
     * Returns the percentage reduction in compact UTF-8 byte size (0.0 to 100.0).
     */
    public double getCompactSizeReductionPercent() {
        if (originalCompactSize <= 0) {
            return 0.0;
        }
        return ((double) (originalCompactSize - finalCompactSize) / originalCompactSize) * 100.0;
    }

    @Override
    public String toString() {
        return String.format(
                "ShrinkResult{originalSize=%dB (compact %dB, %d nodes), finalSize=%dB (compact %dB, %d nodes), "
                        + "compactReduction=%.1f%%, evaluations=%d, cacheHits=%d, acceptedShrinks=%d, "
                        + "elapsed=%dms, stopReason=%s}",
                originalSize,
                originalCompactSize,
                originalNodeCount,
                finalSize,
                finalCompactSize,
                finalNodeCount,
                getCompactSizeReductionPercent(),
                evaluations,
                cacheHits,
                acceptedShrinks,
                elapsedTime.toMillis(),
                stopReason
        );
    }
}
