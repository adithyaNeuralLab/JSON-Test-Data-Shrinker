package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FailureMatchingAndErrorsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void distinguishesTargetExceptionFromUnrelatedExceptions() {
        String input = """
                {
                  "requiredHeader": "v1",
                  "unrelatedField": "should-be-removed",
                  "amount": -500
                }
                """;

        ThrowingJsonConsumer sut = candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            if (!root.has("requiredHeader") || !root.get("requiredHeader").isTextual()) {
                // Unrelated failure caused by deleting a required field!
                throw new NullPointerException("Missing requiredHeader");
            }
            if (root.has("amount") && root.get("amount").asInt() < 0) {
                // Target bug!
                throw new IllegalStateException("negative balance detected");
            }
        };

        ShrinkConfig config = ShrinkConfig.builder()
                .failureMatcher(FailureMatcher.exceptionTypeAndMessageContains(
                        IllegalStateException.class, "negative balance"))
                .build();

        ShrinkResult result = JsonShrinker.shrinkOnFailure(input, sut, config);

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"requiredHeader\":\"\",\"amount\":-1}", result.getMinimizedCompactJson());
        assertTrue(result.getUnrelatedFailures() > 0, "Expected unrelated NPEs to be tracked and rejected");
    }

    @Test
    void shrinkOnFailureAutoMatchesInitialExceptionClassWhenNoMatcherConfigured() {
        String input = "{\"mustExist\":true,\"noise\":123,\"bad\":-100}";

        ThrowingJsonConsumer sut = candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            if (!root.has("mustExist")) {
                throw new IllegalArgumentException("Unrelated validation error");
            }
            if (root.path("bad").asInt(0) < 0) {
                throw new ArithmeticException("overflow on negative value");
            }
        };

        ShrinkResult result = JsonShrinker.create().shrinkOnFailure(input, sut);

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertTrue(result.getMinimizedNode().has("mustExist"));
        assertEquals(-1, result.getMinimizedNode().path("bad").asInt());
        assertTrue(result.getUnrelatedFailures() > 0);
    }

    @Test
    void classifiesTimedOutCandidatesSeparatelyAndRejectsThem() {
        String input = """
                {
                  "hangIfMissing": true,
                  "noise": "drop-this-field",
                  "trigger": 100
                }
                """;

        ShrinkConfig config = ShrinkConfig.builder()
                .evaluationTimeout(Duration.ofMillis(60))
                .timeout(Duration.ofSeconds(10))
                .build();

        ShrinkResult result = JsonShrinker.shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            if (!root.has("hangIfMissing")) {
                Thread.sleep(500); // Exceeds evaluationTimeout
                return true;
            }
            return root.path("trigger").asInt(0) >= 10;
        }, config);

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertTrue(result.getTimeouts() > 0);
        assertTrue(result.getMinimizedNode().has("hangIfMissing"));
        assertEquals(10, result.getMinimizedNode().path("trigger").asInt());
        assertEquals(2, result.getMinimizedNode().size());
    }

    @Test
    void throwsClearInvalidJsonExceptionForMalformedAndTrailingJson(@TempDir Path tempDir) throws Exception {
        InvalidJsonException ex1 = assertThrows(InvalidJsonException.class, () ->
                JsonShrinker.create().shrink("{\"a\": }", c -> true));
        assertTrue(ex1.getLine() >= 1);
        assertTrue(ex1.getMessage().contains("Invalid JSON"));

        assertThrows(InvalidJsonException.class, () ->
                JsonShrinker.create().shrink("   ", c -> true));

        assertThrows(InvalidJsonException.class, () ->
                JsonShrinker.create().shrink("{\"a\":1} trailing", c -> true));

        Path badFile = tempDir.resolve("bad.json");
        Files.writeString(badFile, "{not json", StandardCharsets.UTF_8);
        InvalidJsonException fileEx = assertThrows(InvalidJsonException.class, () ->
                JsonShrinker.create().shrink(badFile, c -> true));
        assertTrue(fileEx.getMessage().contains("bad.json"));

        Path missingFile = tempDir.resolve("does-not-exist.json");
        assertThrows(JsonShrinkException.class, () ->
                JsonShrinker.create().shrink(missingFile, c -> true));
    }

    @Test
    void throwsClearErrorWhenInitialInputDoesNotReproduceTargetFailure() {
        // Case 1: Predicate returns false (PASSED)
        InitialInputDoesNotFailException passedEx = assertThrows(InitialInputDoesNotFailException.class, () ->
                JsonShrinker.create().shrink("{\"a\":1}", c -> false));
        assertEquals(EvaluationOutcome.PASSED, passedEx.getObservedOutcome());

        // Case 2: Consumer completes normally (PASSED)
        InitialInputDoesNotFailException consumerPassedEx = assertThrows(InitialInputDoesNotFailException.class, () ->
                JsonShrinker.create().shrinkOnFailure("{\"a\":1}", c -> { }));
        assertEquals(EvaluationOutcome.PASSED, consumerPassedEx.getObservedOutcome());

        // Case 3: Unrelated exception on initial input
        ShrinkConfig matcherConfig = ShrinkConfig.builder()
                .failureMatcher(FailureMatcher.exceptionType(IllegalStateException.class))
                .build();
        InitialInputDoesNotFailException unrelatedEx = assertThrows(InitialInputDoesNotFailException.class, () ->
                JsonShrinker.shrinkOnFailure("{\"a\":1}", c -> {
                    throw new IllegalArgumentException("wrong bug");
                }, matcherConfig));
        assertEquals(EvaluationOutcome.UNRELATED_FAILURE, unrelatedEx.getObservedOutcome());
        assertInstanceOf(IllegalArgumentException.class, unrelatedEx.getCause());

        // Case 4: Initial input times out
        ShrinkConfig timeoutConfig = ShrinkConfig.builder()
                .evaluationTimeout(Duration.ofMillis(40))
                .build();
        InitialInputDoesNotFailException timeoutEx = assertThrows(InitialInputDoesNotFailException.class, () ->
                JsonShrinker.shrink("{\"a\":1}", c -> {
                    Thread.sleep(300);
                    return true;
                }, timeoutConfig));
        assertEquals(EvaluationOutcome.TIMED_OUT, timeoutEx.getObservedOutcome());

        // Case 5: Initial input violates user constraint
        ShrinkConfig constraintConfig = ShrinkConfig.builder()
                .constraint(node -> node.has("required"))
                .build();
        InitialInputDoesNotFailException constraintEx = assertThrows(InitialInputDoesNotFailException.class, () ->
                JsonShrinker.shrink("{\"a\":1}", c -> true, constraintConfig));
        assertEquals(EvaluationOutcome.CONSTRAINT_VIOLATED, constraintEx.getObservedOutcome());
    }

    @Test
    void failureMatcherCombinatorsAndRootCauseMatchingWork() {
        RuntimeException wrapped = new RuntimeException("wrapper", new IllegalStateException("root-boom"));

        FailureMatcher matcher = FailureMatcher.rootCauseTypeAndMessageContains(
                IllegalStateException.class, "root-boom")
                .and(FailureMatcher.exceptionType(RuntimeException.class))
                .and(FailureMatcher.exceptionType(NullPointerException.class).negate());

        assertTrue(matcher.matches(wrapped));
        assertTrue(FailureMatcher.sameClassAndMessageAs(wrapped).matches(new RuntimeException("wrapper")));
        assertTrue(FailureMatcher.exceptionTypeAndMessageMatches(RuntimeException.class, "wrap.*").matches(wrapped));
    }
}
