package io.github.adithyaneurallab.jsonshrinker.internal;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.adithyaneurallab.jsonshrinker.EvaluationOutcome;
import io.github.adithyaneurallab.jsonshrinker.FailureMatcher;
import io.github.adithyaneurallab.jsonshrinker.FailurePredicate;
import io.github.adithyaneurallab.jsonshrinker.InitialInputDoesNotFailException;
import io.github.adithyaneurallab.jsonshrinker.JsonShrinkException;
import io.github.adithyaneurallab.jsonshrinker.ShrinkConfig;
import io.github.adithyaneurallab.jsonshrinker.ShrinkProgress;
import io.github.adithyaneurallab.jsonshrinker.ShrinkProgressListener;
import io.github.adithyaneurallab.jsonshrinker.ShrinkResult;
import io.github.adithyaneurallab.jsonshrinker.StopReason;
import io.github.adithyaneurallab.jsonshrinker.ThrowingJsonConsumer;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;

/**
 * Coordinates candidate evaluation, strict size checks, constraint enforcement, caching,
 * budgets, per-evaluation timeouts, and progress notifications for a single shrink run.
 */
public final class CandidateEvaluator implements AutoCloseable {

    private final ShrinkConfig config;
    private final ObjectMapper mapper;
    private final String originalJson;
    private final int originalSize;
    private final int originalCompactSize;
    private final int originalNodeCount;
    private final long startNanos;
    private final Long deadlineNanos;
    private final Map<String, EvaluationOutcome> cache;
    private final ExecutorService timeoutExecutor;

    private RawEvaluator rawEvaluator;
    private JsonNode bestNode;
    private String bestCompactJson;
    private int bestBytes;
    private int bestNodeCount;

    private long evaluations;
    private long cacheHits;
    private long acceptedShrinks;
    private long unrelatedFailures;
    private long timeouts;
    private long constraintViolations;
    private StopReason budgetStopReason;

    public CandidateEvaluator(ShrinkConfig config, String originalJson, JsonNode initialNode) {
        this.config = config;
        this.mapper = config.getObjectMapper();
        this.originalJson = originalJson;
        this.originalSize = JsonSizeMetric.utf8ByteLength(originalJson);
        this.bestNode = initialNode.deepCopy();
        this.bestCompactJson = serializeCompact(this.bestNode);
        this.bestBytes = JsonSizeMetric.utf8ByteLength(this.bestCompactJson);
        this.bestNodeCount = JsonSizeMetric.nodeCount(this.bestNode);
        this.originalCompactSize = this.bestBytes;
        this.originalNodeCount = this.bestNodeCount;
        this.startNanos = System.nanoTime();
        this.deadlineNanos = config.getTimeout() != null
                ? this.startNanos + config.getTimeout().toNanos()
                : null;
        this.cache = config.isCachingEnabled() ? createBoundedCache(config.getMaxCacheSize()) : null;
        this.timeoutExecutor = config.getEvaluationTimeout() != null
                ? Executors.newSingleThreadExecutor(r -> {
                    Thread t = new Thread(r, "json-shrinker-eval-timeout");
                    t.setDaemon(true);
                    return t;
                })
                : null;
    }

    /**
     * Verifies that the initial JSON input reproduces the failure under the supplied {@link FailurePredicate}.
     */
    public void verifyInitialPredicate(FailurePredicate predicate) {
        FailureMatcher matcher = config.getFailureMatcher();
        this.rawEvaluator = candidateJson -> evaluatePredicateOnce(predicate, matcher, candidateJson);
        verifyInitialCommon();
    }

    /**
     * Verifies that the initial JSON input fails under the supplied {@link ThrowingJsonConsumer},
     * capturing its exception class as the default {@link FailureMatcher} if none was explicitly configured.
     */
    public void verifyInitialConsumer(ThrowingJsonConsumer consumer) {
        if (!satisfiesConstraints(bestNode, bestCompactJson)) {
            constraintViolations++;
            throw new InitialInputDoesNotFailException(
                    EvaluationOutcome.CONSTRAINT_VIOLATED,
                    "Initial JSON input violates one or more configured user constraints."
            );
        }

        ExecutionResult initialResult = runWithTimeout(() -> evaluateConsumerInitial(consumer, bestCompactJson));
        evaluations++;
        if (cache != null) {
            cache.put(bestCompactJson, initialResult.outcome());
        }

        if (initialResult.outcome() != EvaluationOutcome.REPRODUCED) {
            throw buildInitialFailureException(initialResult);
        }

        FailureMatcher effectiveMatcher = config.getFailureMatcher() != null
                ? config.getFailureMatcher()
                : FailureMatcher.sameClassAs(initialResult.thrown());

        this.rawEvaluator = candidateJson -> evaluateConsumerWithMatcher(consumer, effectiveMatcher, candidateJson);
        emitProgress("start");
    }

    private void verifyInitialCommon() {
        if (!satisfiesConstraints(bestNode, bestCompactJson)) {
            constraintViolations++;
            throw new InitialInputDoesNotFailException(
                    EvaluationOutcome.CONSTRAINT_VIOLATED,
                    "Initial JSON input violates one or more configured user constraints."
            );
        }

        ExecutionResult initialResult = runWithTimeout(() -> rawEvaluator.evaluate(bestCompactJson));
        evaluations++;
        if (cache != null) {
            cache.put(bestCompactJson, initialResult.outcome());
        }

        if (initialResult.outcome() != EvaluationOutcome.REPRODUCED) {
            throw buildInitialFailureException(initialResult);
        }

        emitProgress("start");
    }

    private InitialInputDoesNotFailException buildInitialFailureException(ExecutionResult result) {
        return switch (result.outcome()) {
            case PASSED -> new InitialInputDoesNotFailException(
                    EvaluationOutcome.PASSED,
                    "Initial JSON input did not reproduce the target failure (evaluation passed)."
            );
            case UNRELATED_FAILURE -> new InitialInputDoesNotFailException(
                    EvaluationOutcome.UNRELATED_FAILURE,
                    "Initial JSON input threw an exception that did not match the configured FailureMatcher: "
                            + formatThrowable(result.thrown()),
                    result.thrown()
            );
            case TIMED_OUT -> new InitialInputDoesNotFailException(
                    EvaluationOutcome.TIMED_OUT,
                    "Initial JSON input exceeded the configured evaluation timeout of "
                            + config.getEvaluationTimeout() + "."
            );
            case CONSTRAINT_VIOLATED -> new InitialInputDoesNotFailException(
                    EvaluationOutcome.CONSTRAINT_VIOLATED,
                    "Initial JSON input violated a configured constraint."
            );
            case REPRODUCED -> throw new IllegalStateException("Unexpected REPRODUCED outcome");
        };
    }

    /**
     * Tests a candidate {@link JsonNode}. Accepts and updates the current best only if the candidate
     * is strictly smaller/simpler, satisfies all user constraints, and reproduces the target failure.
     */
    public boolean tryCandidate(JsonNode candidate, String phase) {
        if (candidate == null || isBudgetExhausted()) {
            return false;
        }

        String candidateCompact = serializeCompact(candidate);
        int candidateBytes = JsonSizeMetric.utf8ByteLength(candidateCompact);
        int candidateNodes = JsonSizeMetric.nodeCount(candidate);

        if (!JsonSizeMetric.isStrictlyBetter(
                candidateBytes, candidateNodes, candidateCompact,
                bestBytes, bestNodeCount, bestCompactJson)) {
            return false;
        }

        if (!satisfiesConstraints(candidate, candidateCompact)) {
            constraintViolations++;
            return false;
        }

        if (cache != null && cache.containsKey(candidateCompact)) {
            cacheHits++;
            return false;
        }

        if (!checkBudgetBeforeEvaluation()) {
            return false;
        }

        ExecutionResult result = runWithTimeout(() -> rawEvaluator.evaluate(candidateCompact));
        evaluations++;

        if (cache != null) {
            cache.put(candidateCompact, result.outcome());
        }

        switch (result.outcome()) {
            case REPRODUCED -> {
                bestNode = candidate.deepCopy();
                bestCompactJson = candidateCompact;
                bestBytes = candidateBytes;
                bestNodeCount = candidateNodes;
                acceptedShrinks++;
                emitProgress(phase);
                return true;
            }
            case UNRELATED_FAILURE -> unrelatedFailures++;
            case TIMED_OUT -> timeouts++;
            case PASSED, CONSTRAINT_VIOLATED -> {
                // rejected
            }
        }
        return false;
    }

    public JsonNode getBestNode() {
        return bestNode;
    }

    public boolean isBudgetExhausted() {
        if (budgetStopReason != null) {
            return true;
        }
        if (deadlineNanos != null && System.nanoTime() >= deadlineNanos) {
            budgetStopReason = StopReason.TIME_BUDGET_EXHAUSTED;
            return true;
        }
        return false;
    }

    private boolean checkBudgetBeforeEvaluation() {
        if (budgetStopReason != null) {
            return false;
        }
        if (deadlineNanos != null && System.nanoTime() >= deadlineNanos) {
            budgetStopReason = StopReason.TIME_BUDGET_EXHAUSTED;
            return false;
        }
        if (evaluations >= config.getMaxEvaluations()) {
            budgetStopReason = StopReason.EVALUATION_BUDGET_EXHAUSTED;
            return false;
        }
        return true;
    }

    public ShrinkResult buildResult() {
        StopReason finalStopReason = budgetStopReason != null ? budgetStopReason : StopReason.LOCAL_MINIMUM;
        emitProgress("complete");

        String prettyJson = serializePretty(bestNode);
        String returnedJson = config.isPrettyPrintResult() ? prettyJson : bestCompactJson;
        int returnedSize = JsonSizeMetric.utf8ByteLength(returnedJson);

        return new ShrinkResult(
                originalJson,
                returnedJson,
                bestCompactJson,
                prettyJson,
                bestNode,
                originalSize,
                returnedSize,
                originalCompactSize,
                bestBytes,
                originalNodeCount,
                bestNodeCount,
                evaluations,
                cacheHits,
                acceptedShrinks,
                unrelatedFailures,
                timeouts,
                constraintViolations,
                elapsedDuration(),
                finalStopReason
        );
    }

    private boolean satisfiesConstraints(JsonNode node, String compactJson) {
        for (Predicate<JsonNode> constraint : config.getNodeConstraints()) {
            if (!constraint.test(node)) {
                return false;
            }
        }
        for (Predicate<String> constraint : config.getJsonConstraints()) {
            if (!constraint.test(compactJson)) {
                return false;
            }
        }
        return true;
    }

    private ExecutionResult evaluatePredicateOnce(
            FailurePredicate predicate,
            FailureMatcher matcher,
            String candidateJson
    ) {
        try {
            boolean reproduced = predicate.reproducesFailure(candidateJson);
            return new ExecutionResult(reproduced ? EvaluationOutcome.REPRODUCED : EvaluationOutcome.PASSED, null);
        } catch (Throwable t) {
            if (matcher != null && matcher.matches(t)) {
                return new ExecutionResult(EvaluationOutcome.REPRODUCED, t);
            }
            return new ExecutionResult(EvaluationOutcome.UNRELATED_FAILURE, t);
        }
    }

    private ExecutionResult evaluateConsumerInitial(ThrowingJsonConsumer consumer, String candidateJson) {
        try {
            consumer.accept(candidateJson);
            return new ExecutionResult(EvaluationOutcome.PASSED, null);
        } catch (Throwable t) {
            FailureMatcher configured = config.getFailureMatcher();
            if (configured == null || configured.matches(t)) {
                return new ExecutionResult(EvaluationOutcome.REPRODUCED, t);
            }
            return new ExecutionResult(EvaluationOutcome.UNRELATED_FAILURE, t);
        }
    }

    private ExecutionResult evaluateConsumerWithMatcher(
            ThrowingJsonConsumer consumer,
            FailureMatcher matcher,
            String candidateJson
    ) {
        try {
            consumer.accept(candidateJson);
            return new ExecutionResult(EvaluationOutcome.PASSED, null);
        } catch (Throwable t) {
            if (matcher.matches(t)) {
                return new ExecutionResult(EvaluationOutcome.REPRODUCED, t);
            }
            return new ExecutionResult(EvaluationOutcome.UNRELATED_FAILURE, t);
        }
    }

    private ExecutionResult runWithTimeout(SupplierWithResult task) {
        if (timeoutExecutor == null) {
            return task.get();
        }
        long waitNanos = config.getEvaluationTimeout().toNanos();
        if (deadlineNanos != null) {
            long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0) {
                budgetStopReason = StopReason.TIME_BUDGET_EXHAUSTED;
                return new ExecutionResult(EvaluationOutcome.TIMED_OUT, null);
            }
            waitNanos = Math.min(waitNanos, remainingNanos);
        }
        Future<ExecutionResult> future = timeoutExecutor.submit(task::get);
        try {
            return future.get(waitNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            future.cancel(true);
            return new ExecutionResult(EvaluationOutcome.TIMED_OUT, null);
        } catch (InterruptedException e) {
            future.cancel(true);
            Thread.currentThread().interrupt();
            return new ExecutionResult(EvaluationOutcome.TIMED_OUT, e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            return new ExecutionResult(EvaluationOutcome.UNRELATED_FAILURE, cause);
        }
    }

    private void emitProgress(String phase) {
        ShrinkProgressListener listener = config.getProgressListener();
        if (listener == null) {
            return;
        }
        listener.onProgress(new ShrinkProgress(
                phase,
                originalCompactSize,
                bestBytes,
                originalNodeCount,
                bestNodeCount,
                evaluations,
                cacheHits,
                acceptedShrinks,
                elapsedDuration(),
                bestCompactJson
        ));
    }

    private Duration elapsedDuration() {
        return Duration.ofNanos(Math.max(0L, System.nanoTime() - startNanos));
    }

    private String serializeCompact(JsonNode node) {
        try {
            return mapper.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new JsonShrinkException("Failed to serialize JSON candidate", e);
        }
    }

    private String serializePretty(JsonNode node) {
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new JsonShrinkException("Failed to pretty-print minimized JSON", e);
        }
    }

    private static String formatThrowable(Throwable t) {
        if (t == null) {
            return "<none>";
        }
        String msg = t.getMessage();
        return msg == null ? t.getClass().getName() : t.getClass().getName() + ": " + msg;
    }

    private static Map<String, EvaluationOutcome> createBoundedCache(int maxSize) {
        return new LinkedHashMap<>(Math.min(maxSize, 1024), 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, EvaluationOutcome> eldest) {
                return size() > maxSize;
            }
        };
    }

    @Override
    public void close() {
        if (timeoutExecutor != null) {
            timeoutExecutor.shutdownNow();
        }
    }

    @FunctionalInterface
    private interface RawEvaluator {
        ExecutionResult evaluate(String candidateJson);
    }

    @FunctionalInterface
    private interface SupplierWithResult {
        ExecutionResult get();
    }

    private record ExecutionResult(EvaluationOutcome outcome, Throwable thrown) {
    }
}
