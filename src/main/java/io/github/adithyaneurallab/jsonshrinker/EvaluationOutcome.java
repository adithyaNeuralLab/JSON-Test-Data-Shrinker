package io.github.adithyaneurallab.jsonshrinker;

/**
 * Classification of the result of evaluating a single candidate JSON input.
 */
public enum EvaluationOutcome {
    /**
     * The candidate reproduced the target failure.
     */
    REPRODUCED,

    /**
     * The candidate ran normally without failing (or the failure predicate returned {@code false}).
     */
    PASSED,

    /**
     * The candidate failed with an exception that did not match the target failure matcher.
     */
    UNRELATED_FAILURE,

    /**
     * The candidate evaluation exceeded the configured per-evaluation timeout.
     */
    TIMED_OUT,

    /**
     * The candidate violated a configured user constraint or protected path invariant and was skipped.
     */
    CONSTRAINT_VIOLATED
}
