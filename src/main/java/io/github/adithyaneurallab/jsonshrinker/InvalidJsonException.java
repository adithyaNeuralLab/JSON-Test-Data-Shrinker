package io.github.adithyaneurallab.jsonshrinker;

/**
 * Thrown when the input provided to {@link JsonShrinker} cannot be parsed as valid JSON.
 */
public class InvalidJsonException extends JsonShrinkException {

    private final int line;
    private final int column;

    public InvalidJsonException(String message, Throwable cause) {
        this(message, -1, -1, cause);
    }

    public InvalidJsonException(String message, int line, int column, Throwable cause) {
        super(message, cause);
        this.line = line;
        this.column = column;
    }

    /**
     * Returns the 1-based line number where the syntax error occurred, or {@code -1} if unavailable.
     */
    public int getLine() {
        return line;
    }

    /**
     * Returns the 1-based column number where the syntax error occurred, or {@code -1} if unavailable.
     */
    public int getColumn() {
        return column;
    }
}
