package io.github.adithyaneurallab.jsonshrinker;

/**
 * User-supplied predicate that tests whether a candidate JSON string reproduces the target failure.
 * <p>
 * Return {@code true} when the target bug is reproduced, or {@code false} when the input passes.
 * If this predicate throws an exception, it is evaluated against {@link ShrinkConfig#getFailureMatcher()}
 * if configured; otherwise it is treated as {@link EvaluationOutcome#UNRELATED_FAILURE}.
 */
@FunctionalInterface
public interface FailurePredicate {

    /**
     * Tests the candidate JSON string.
     *
     * @param candidateJson valid JSON text to test
     * @return {@code true} if the candidate reproduces the target failure, {@code false} otherwise
     * @throws Throwable any exception thrown during evaluation
     */
    boolean reproducesFailure(String candidateJson) throws Throwable;
}
