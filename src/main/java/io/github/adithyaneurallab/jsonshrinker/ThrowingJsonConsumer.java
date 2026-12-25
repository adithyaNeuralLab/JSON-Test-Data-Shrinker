package io.github.adithyaneurallab.jsonshrinker;

/**
 * Functional interface representing a test or system-under-test invocation that consumes a JSON string
 * and throws a {@link Throwable} when it fails.
 * <p>
 * Normal completion is treated as {@link EvaluationOutcome#PASSED}. Thrown exceptions are matched
 * against {@link ShrinkConfig#getFailureMatcher()} (or automatically against the initial failure's
 * exception class if no matcher is explicitly configured).
 */
@FunctionalInterface
public interface ThrowingJsonConsumer {

    /**
     * Executes the code under test with the given candidate JSON string.
     *
     * @param candidateJson valid JSON text to pass to the code under test
     * @throws Throwable if the test or code under test fails
     */
    void accept(String candidateJson) throws Throwable;
}
