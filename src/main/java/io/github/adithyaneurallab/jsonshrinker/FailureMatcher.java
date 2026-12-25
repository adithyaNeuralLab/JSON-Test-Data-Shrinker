package io.github.adithyaneurallab.jsonshrinker;

import java.util.Objects;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Predicate that determines whether a thrown {@link Throwable} represents the target failure
 * being reproduced, distinguishing it from unrelated exceptions.
 */
@FunctionalInterface
public interface FailureMatcher {

    /**
     * Returns {@code true} if the given throwable matches the target failure.
     */
    boolean matches(Throwable throwable);

    /**
     * Combines this matcher with another using logical AND.
     */
    default FailureMatcher and(FailureMatcher other) {
        Objects.requireNonNull(other, "other");
        return t -> t != null && this.matches(t) && other.matches(t);
    }

    /**
     * Combines this matcher with another using logical OR.
     */
    default FailureMatcher or(FailureMatcher other) {
        Objects.requireNonNull(other, "other");
        return t -> t != null && (this.matches(t) || other.matches(t));
    }

    /**
     * Returns a matcher that negates this matcher for non-null throwables.
     */
    default FailureMatcher negate() {
        return t -> t != null && !this.matches(t);
    }

    /**
     * Matches any non-null {@link Throwable}.
     */
    static FailureMatcher anyThrowable() {
        return Objects::nonNull;
    }

    /**
     * Matches any throwable that is an instance of {@code type} (including subclasses).
     */
    static FailureMatcher exceptionType(Class<? extends Throwable> type) {
        Objects.requireNonNull(type, "type");
        return type::isInstance;
    }

    /**
     * Matches only throwables whose runtime class is exactly {@code type}.
     */
    static FailureMatcher exactExceptionType(Class<? extends Throwable> type) {
        Objects.requireNonNull(type, "type");
        return t -> t != null && t.getClass().equals(type);
    }

    /**
     * Matches throwables of {@code type} whose message contains {@code substring}.
     */
    static FailureMatcher exceptionTypeAndMessageContains(Class<? extends Throwable> type, String substring) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(substring, "substring");
        return t -> type.isInstance(t) && t.getMessage() != null && t.getMessage().contains(substring);
    }

    /**
     * Matches throwables of {@code type} whose message matches {@code pattern}.
     */
    static FailureMatcher exceptionTypeAndMessageMatches(Class<? extends Throwable> type, Pattern pattern) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(pattern, "pattern");
        return t -> type.isInstance(t) && t.getMessage() != null && pattern.matcher(t.getMessage()).find();
    }

    /**
     * Matches throwables of {@code type} whose message matches the given regular expression.
     */
    static FailureMatcher exceptionTypeAndMessageMatches(Class<? extends Throwable> type, String regex) {
        Objects.requireNonNull(regex, "regex");
        return exceptionTypeAndMessageMatches(type, Pattern.compile(regex));
    }

    /**
     * Matches throwables whose root cause (innermost cause in the chain) is an instance of {@code causeType}.
     */
    static FailureMatcher rootCauseType(Class<? extends Throwable> causeType) {
        Objects.requireNonNull(causeType, "causeType");
        return t -> t != null && causeType.isInstance(rootCause(t));
    }

    /**
     * Matches throwables whose root cause is an instance of {@code causeType} and has a message
     * containing {@code substring}.
     */
    static FailureMatcher rootCauseTypeAndMessageContains(Class<? extends Throwable> causeType, String substring) {
        Objects.requireNonNull(causeType, "causeType");
        Objects.requireNonNull(substring, "substring");
        return t -> {
            if (t == null) {
                return false;
            }
            Throwable root = rootCause(t);
            return causeType.isInstance(root) && root.getMessage() != null && root.getMessage().contains(substring);
        };
    }

    /**
     * Matches throwables with the same runtime class as {@code reference}.
     */
    static FailureMatcher sameClassAs(Throwable reference) {
        Objects.requireNonNull(reference, "reference");
        Class<? extends Throwable> expectedClass = reference.getClass();
        return t -> t != null && expectedClass.equals(t.getClass());
    }

    /**
     * Matches throwables with the same runtime class and exact message as {@code reference}.
     */
    static FailureMatcher sameClassAndMessageAs(Throwable reference) {
        Objects.requireNonNull(reference, "reference");
        Class<? extends Throwable> expectedClass = reference.getClass();
        String expectedMessage = reference.getMessage();
        return t -> t != null
                && expectedClass.equals(t.getClass())
                && Objects.equals(expectedMessage, t.getMessage());
    }

    /**
     * Matches throwables with the same runtime class and top stack frame (class, method, line number)
     * as {@code reference}.
     */
    static FailureMatcher sameClassAndTopFrameAs(Throwable reference) {
        Objects.requireNonNull(reference, "reference");
        Class<? extends Throwable> expectedClass = reference.getClass();
        StackTraceElement expectedFrame = topFrame(reference);
        return t -> t != null
                && expectedClass.equals(t.getClass())
                && Objects.equals(expectedFrame, topFrame(t));
    }

    /**
     * Wraps a general predicate as a {@link FailureMatcher}.
     */
    static FailureMatcher matching(Predicate<Throwable> predicate) {
        Objects.requireNonNull(predicate, "predicate");
        return t -> t != null && predicate.test(t);
    }

    private static Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private static StackTraceElement topFrame(Throwable throwable) {
        StackTraceElement[] trace = throwable.getStackTrace();
        return trace != null && trace.length > 0 ? trace[0] : null;
    }
}
