package io.github.adithyaneurallab.jsonshrinker;

/**
 * Base runtime exception for errors raised by JSON Test Data Shrinker.
 */
public class JsonShrinkException extends RuntimeException {

    public JsonShrinkException(String message) {
        super(message);
    }

    public JsonShrinkException(String message, Throwable cause) {
        super(message, cause);
    }
}
