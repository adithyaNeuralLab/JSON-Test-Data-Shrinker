package io.github.adithyaneurallab.jsonshrinker;

import java.util.Objects;

/**
 * Thrown when the initial JSON input fails to reproduce the target failure before shrinking begins.
 */
public class InitialInputDoesNotFailException extends JsonShrinkException {

    private final EvaluationOutcome observedOutcome;

    public InitialInputDoesNotFailException(EvaluationOutcome observedOutcome, String message) {
        super(message);
        this.observedOutcome = Objects.requireNonNull(observedOutcome, "observedOutcome");
    }

    public InitialInputDoesNotFailException(EvaluationOutcome observedOutcome, String message, Throwable cause) {
        super(message, cause);
        this.observedOutcome = Objects.requireNonNull(observedOutcome, "observedOutcome");
    }

    /**
     * Returns the {@link EvaluationOutcome} observed when evaluating the initial input.
     */
    public EvaluationOutcome getObservedOutcome() {
        return observedOutcome;
    }
}
