package io.github.adithyaneurallab.jsonshrinker;

/**
 * Reason why the shrinking process terminated.
 */
public enum StopReason {
    /**
     * A full shrinking pass completed with no configured transformation producing a smaller failing candidate.
     * <p>
     * Note: This indicates a local minimum with respect to the configured strategies, not a proven globally
     * smallest JSON input.
     */
    LOCAL_MINIMUM,

    /**
     * Shrinking stopped because the configured maximum number of candidate evaluations was reached.
     */
    EVALUATION_BUDGET_EXHAUSTED,

    /**
     * Shrinking stopped because the configured overall time budget was exhausted.
     */
    TIME_BUDGET_EXHAUSTED
}
