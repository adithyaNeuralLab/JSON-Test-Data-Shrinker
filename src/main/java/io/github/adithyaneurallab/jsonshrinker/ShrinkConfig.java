package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Immutable configuration controlling how {@link JsonShrinker} shrinks JSON inputs.
 */
public final class ShrinkConfig {

    public static final int DEFAULT_MAX_EVALUATIONS = 10_000;
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);
    public static final int DEFAULT_MAX_CACHE_SIZE = 100_000;

    private final int maxEvaluations;
    private final Duration timeout;
    private final Duration evaluationTimeout;
    private final FailureMatcher failureMatcher;
    private final Set<String> protectedPaths;
    private final List<Predicate<JsonNode>> nodeConstraints;
    private final List<Predicate<String>> jsonConstraints;
    private final boolean cachingEnabled;
    private final int maxCacheSize;
    private final boolean prettyPrintResult;
    private final boolean shrinkObjects;
    private final boolean shrinkArrays;
    private final boolean simplifyStructures;
    private final boolean shrinkStrings;
    private final boolean shrinkNumbers;
    private final boolean shrinkBooleans;
    private final ShrinkProgressListener progressListener;
    private final ObjectMapper objectMapper;

    private ShrinkConfig(Builder builder) {
        this.maxEvaluations = builder.maxEvaluations;
        this.timeout = builder.timeout;
        this.evaluationTimeout = builder.evaluationTimeout;
        this.failureMatcher = builder.failureMatcher;
        this.protectedPaths = Collections.unmodifiableSet(new LinkedHashSet<>(builder.protectedPaths));
        this.nodeConstraints = List.copyOf(builder.nodeConstraints);
        this.jsonConstraints = List.copyOf(builder.jsonConstraints);
        this.cachingEnabled = builder.cachingEnabled;
        this.maxCacheSize = builder.maxCacheSize;
        this.prettyPrintResult = builder.prettyPrintResult;
        this.shrinkObjects = builder.shrinkObjects;
        this.shrinkArrays = builder.shrinkArrays;
        this.simplifyStructures = builder.simplifyStructures;
        this.shrinkStrings = builder.shrinkStrings;
        this.shrinkNumbers = builder.shrinkNumbers;
        this.shrinkBooleans = builder.shrinkBooleans;
        this.progressListener = builder.progressListener;
        this.objectMapper = builder.objectMapper != null ? builder.objectMapper.copy() : new ObjectMapper();
    }

    /**
     * Returns a default configuration.
     */
    public static ShrinkConfig defaults() {
        return builder().build();
    }

    /**
     * Creates a new fluent {@link Builder}.
     */
    public static Builder builder() {
        return new Builder();
    }

    public int getMaxEvaluations() {
        return maxEvaluations;
    }

    public Duration getTimeout() {
        return timeout;
    }

    public Duration getEvaluationTimeout() {
        return evaluationTimeout;
    }

    public FailureMatcher getFailureMatcher() {
        return failureMatcher;
    }

    public Set<String> getProtectedPaths() {
        return protectedPaths;
    }

    public List<Predicate<JsonNode>> getNodeConstraints() {
        return nodeConstraints;
    }

    public List<Predicate<String>> getJsonConstraints() {
        return jsonConstraints;
    }

    public boolean isCachingEnabled() {
        return cachingEnabled;
    }

    public int getMaxCacheSize() {
        return maxCacheSize;
    }

    public boolean isPrettyPrintResult() {
        return prettyPrintResult;
    }

    public boolean isShrinkObjects() {
        return shrinkObjects;
    }

    public boolean isShrinkArrays() {
        return shrinkArrays;
    }

    public boolean isSimplifyStructures() {
        return simplifyStructures;
    }

    public boolean isShrinkStrings() {
        return shrinkStrings;
    }

    public boolean isShrinkNumbers() {
        return shrinkNumbers;
    }

    public boolean isShrinkBooleans() {
        return shrinkBooleans;
    }

    public ShrinkProgressListener getProgressListener() {
        return progressListener;
    }

    public ObjectMapper getObjectMapper() {
        return objectMapper;
    }

    /**
     * Fluent builder for {@link ShrinkConfig}.
     */
    public static final class Builder {
        private int maxEvaluations = DEFAULT_MAX_EVALUATIONS;
        private Duration timeout = DEFAULT_TIMEOUT;
        private Duration evaluationTimeout;
        private FailureMatcher failureMatcher;
        private final Set<String> protectedPaths = new LinkedHashSet<>();
        private final List<Predicate<JsonNode>> nodeConstraints = new ArrayList<>();
        private final List<Predicate<String>> jsonConstraints = new ArrayList<>();
        private boolean cachingEnabled = true;
        private int maxCacheSize = DEFAULT_MAX_CACHE_SIZE;
        private boolean prettyPrintResult = false;
        private boolean shrinkObjects = true;
        private boolean shrinkArrays = true;
        private boolean simplifyStructures = true;
        private boolean shrinkStrings = true;
        private boolean shrinkNumbers = true;
        private boolean shrinkBooleans = true;
        private ShrinkProgressListener progressListener;
        private ObjectMapper objectMapper;

        private Builder() {
        }

        /**
         * Sets the maximum number of candidate evaluations (including the initial check).
         * Must be at least 1.
         */
        public Builder maxEvaluations(int maxEvaluations) {
            if (maxEvaluations < 1) {
                throw new IllegalArgumentException("maxEvaluations must be at least 1, got: " + maxEvaluations);
            }
            this.maxEvaluations = maxEvaluations;
            return this;
        }

        /**
         * Sets the overall wall-clock time budget for shrinking. Pass {@code null} to disable the time budget.
         */
        public Builder timeout(Duration timeout) {
            if (timeout != null && (timeout.isNegative() || timeout.isZero())) {
                throw new IllegalArgumentException("timeout must be positive or null, got: " + timeout);
            }
            this.timeout = timeout;
            return this;
        }

        /**
         * Sets the maximum duration allowed for a single candidate evaluation.
         * Candidates exceeding this limit are classified as {@link EvaluationOutcome#TIMED_OUT}.
         * Pass {@code null} to run evaluations without a per-evaluation timeout.
         */
        public Builder evaluationTimeout(Duration evaluationTimeout) {
            if (evaluationTimeout != null && (evaluationTimeout.isNegative() || evaluationTimeout.isZero())) {
                throw new IllegalArgumentException(
                        "evaluationTimeout must be positive or null, got: " + evaluationTimeout);
            }
            this.evaluationTimeout = evaluationTimeout;
            return this;
        }

        /**
         * Sets the {@link FailureMatcher} used to distinguish the target failure from unrelated exceptions.
         */
        public Builder failureMatcher(FailureMatcher failureMatcher) {
            this.failureMatcher = failureMatcher;
            return this;
        }

        /**
         * Adds a JSON path expression that must be preserved untouched during shrinking.
         * <p>
         * Supported path syntax:
         * <ul>
         *   <li>{@code $} — root node</li>
         *   <li>{@code $.field.nested} — dot-separated object fields</li>
         *   <li>{@code $['field.with.dots']} — bracket-quoted object fields</li>
         *   <li>{@code $.items[0]} — specific array element index</li>
         *   <li>{@code $.items[*].id} — wildcard array elements</li>
         * </ul>
         */
        public Builder protectPath(String path) {
            Objects.requireNonNull(path, "path");
            String trimmed = path.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("Protected path must not be blank");
            }
            this.protectedPaths.add(trimmed);
            return this;
        }

        /**
         * Adds multiple protected JSON path expressions.
         */
        public Builder protectPaths(Collection<String> paths) {
            Objects.requireNonNull(paths, "paths");
            for (String path : paths) {
                protectPath(path);
            }
            return this;
        }

        /**
         * Adds a user-defined structural constraint that every candidate {@link JsonNode} must satisfy.
         * Candidates failing any constraint are skipped before invoking the failure predicate.
         */
        public Builder constraint(Predicate<JsonNode> constraint) {
            this.nodeConstraints.add(Objects.requireNonNull(constraint, "constraint"));
            return this;
        }

        /**
         * Adds a user-defined constraint operating on the serialized JSON string of each candidate.
         */
        public Builder jsonConstraint(Predicate<String> constraint) {
            this.jsonConstraints.add(Objects.requireNonNull(constraint, "constraint"));
            return this;
        }

        /**
         * Enables or disables caching of previously evaluated candidates (default: {@code true}).
         */
        public Builder cachingEnabled(boolean cachingEnabled) {
            this.cachingEnabled = cachingEnabled;
            return this;
        }

        /**
         * Sets the maximum number of evaluated candidates kept in the in-memory cache (default: 100,000).
         */
        public Builder maxCacheSize(int maxCacheSize) {
            if (maxCacheSize < 1) {
                throw new IllegalArgumentException("maxCacheSize must be at least 1, got: " + maxCacheSize);
            }
            this.maxCacheSize = maxCacheSize;
            return this;
        }

        /**
         * Controls whether {@link ShrinkResult#getMinimizedJson()} is pretty-printed (default: {@code false}).
         */
        public Builder prettyPrintResult(boolean prettyPrintResult) {
            this.prettyPrintResult = prettyPrintResult;
            return this;
        }

        /**
         * Enables or disables recursive removal of object fields (default: {@code true}).
         */
        public Builder shrinkObjects(boolean shrinkObjects) {
            this.shrinkObjects = shrinkObjects;
            return this;
        }

        /**
         * Enables or disables deletion of array elements and chunks (default: {@code true}).
         */
        public Builder shrinkArrays(boolean shrinkArrays) {
            this.shrinkArrays = shrinkArrays;
            return this;
        }

        /**
         * Enables or disables structural simplification such as emptying containers, replacing with {@code null},
         * or unwrapping nested values (default: {@code true}).
         */
        public Builder simplifyStructures(boolean simplifyStructures) {
            this.simplifyStructures = simplifyStructures;
            return this;
        }

        /**
         * Enables or disables string shortening and character simplification (default: {@code true}).
         */
        public Builder shrinkStrings(boolean shrinkStrings) {
            this.shrinkStrings = shrinkStrings;
            return this;
        }

        /**
         * Enables or disables numeric reduction toward simpler values such as zero (default: {@code true}).
         */
        public Builder shrinkNumbers(boolean shrinkNumbers) {
            this.shrinkNumbers = shrinkNumbers;
            return this;
        }

        /**
         * Enables or disables boolean simplification (default: {@code true}).
         */
        public Builder shrinkBooleans(boolean shrinkBooleans) {
            this.shrinkBooleans = shrinkBooleans;
            return this;
        }

        /**
         * Sets an optional progress callback invoked as shrinking progresses.
         */
        public Builder progressListener(ShrinkProgressListener progressListener) {
            this.progressListener = progressListener;
            return this;
        }

        /**
         * Supplies a custom Jackson {@link ObjectMapper} (a defensive copy is stored).
         */
        public Builder objectMapper(ObjectMapper objectMapper) {
            this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
            return this;
        }

        public ShrinkConfig build() {
            return new ShrinkConfig(this);
        }
    }
}
