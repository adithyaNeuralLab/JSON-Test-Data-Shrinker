package io.github.adithyaneurallab.jsonshrinker.internal;

/**
 * Internal abstraction for a single deterministic JSON shrinking strategy.
 */
public interface ShrinkStrategy {

    /**
     * Short human-readable identifier for this strategy, reported in progress callbacks.
     */
    String name();

    /**
     * Attempts to shrink {@link CandidateEvaluator#getBestNode()} using this strategy.
     *
     * @return {@code true} if at least one strictly smaller reproducing candidate was accepted
     */
    boolean shrink(CandidateEvaluator evaluator, PathProtector pathProtector);
}
