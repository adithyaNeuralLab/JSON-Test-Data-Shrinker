package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.adithyaneurallab.jsonshrinker.internal.ShrinkEngine;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Main entry point for shrinking large failing JSON inputs into smaller valid JSON reproducers.
 * <p>
 * Instances of {@code JsonShrinker} are immutable and thread-safe (provided the supplied
 * {@link FailurePredicate}, constraints, and progress listener are thread-safe if invoked concurrently).
 * <p>
 * Example using a boolean predicate:
 * <pre>{@code
 * ShrinkResult result = JsonShrinker.create()
 *     .shrink(largeJson, candidate -> reproducesBug(candidate));
 * }</pre>
 * <p>
 * Example wrapping a throwing test with a {@link FailureMatcher}:
 * <pre>{@code
 * ShrinkConfig config = ShrinkConfig.builder()
 *     .failureMatcher(FailureMatcher.exceptionTypeAndMessageContains(
 *         IllegalStateException.class, "negative balance"))
 *     .protectPath("$.schemaVersion")
 *     .build();
 * ShrinkResult result = JsonShrinker.shrinkOnFailure(largeJson, service::process, config);
 * }</pre>
 */
public final class JsonShrinker {

    private final ShrinkConfig config;

    private JsonShrinker(ShrinkConfig config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * Creates a {@link JsonShrinker} with {@link ShrinkConfig#defaults()}.
     */
    public static JsonShrinker create() {
        return new JsonShrinker(ShrinkConfig.defaults());
    }

    /**
     * Creates a {@link JsonShrinker} with the specified {@link ShrinkConfig}.
     */
    public static JsonShrinker create(ShrinkConfig config) {
        return new JsonShrinker(config);
    }

    /**
     * Returns the configuration used by this shrinker instance.
     */
    public ShrinkConfig getConfig() {
        return config;
    }

    /**
     * Shrinks the given JSON string using the supplied {@link FailurePredicate}.
     *
     * @throws InvalidJsonException            if {@code json} is not valid JSON
     * @throws InitialInputDoesNotFailException if {@code json} does not reproduce the target failure
     */
    public ShrinkResult shrink(String json, FailurePredicate predicate) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(predicate, "predicate");
        return new ShrinkEngine(config).shrinkWithPredicate(json, null, predicate);
    }

    /**
     * Reads JSON from {@code jsonFile} (UTF-8) and shrinks it using the supplied {@link FailurePredicate}.
     *
     * @throws JsonShrinkException              if the file cannot be read
     * @throws InvalidJsonException             if the file does not contain valid JSON
     * @throws InitialInputDoesNotFailException if the file content does not reproduce the target failure
     */
    public ShrinkResult shrink(Path jsonFile, FailurePredicate predicate) {
        Objects.requireNonNull(jsonFile, "jsonFile");
        Objects.requireNonNull(predicate, "predicate");
        String json = readFile(jsonFile);
        return new ShrinkEngine(config).shrinkWithPredicate(json, jsonFile.toString(), predicate);
    }

    /**
     * Reads JSON from {@code jsonFile} (UTF-8) and shrinks it using the supplied {@link FailurePredicate}.
     */
    public ShrinkResult shrink(File jsonFile, FailurePredicate predicate) {
        Objects.requireNonNull(jsonFile, "jsonFile");
        return shrink(jsonFile.toPath(), predicate);
    }

    /**
     * Shrinks a parsed Jackson {@link JsonNode} using the supplied {@link FailurePredicate}.
     */
    public ShrinkResult shrink(JsonNode node, FailurePredicate predicate) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(predicate, "predicate");
        return new ShrinkEngine(config).shrinkNodeWithPredicate(node, predicate);
    }

    /**
     * Shrinks the given JSON string by running {@code test} and accepting candidates that throw a matching failure.
     * <p>
     * If {@link ShrinkConfig#getFailureMatcher()} is set, candidates must match it. Otherwise, the shrinker
     * captures the exception thrown by the initial input and matches subsequent candidates with the same
     * runtime exception class.
     */
    public ShrinkResult shrinkOnFailure(String json, ThrowingJsonConsumer test) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(test, "test");
        return new ShrinkEngine(config).shrinkWithConsumer(json, null, test);
    }

    /**
     * Reads JSON from {@code jsonFile} (UTF-8) and shrinks it by running {@code test}.
     */
    public ShrinkResult shrinkOnFailure(Path jsonFile, ThrowingJsonConsumer test) {
        Objects.requireNonNull(jsonFile, "jsonFile");
        Objects.requireNonNull(test, "test");
        String json = readFile(jsonFile);
        return new ShrinkEngine(config).shrinkWithConsumer(json, jsonFile.toString(), test);
    }

    /**
     * Reads JSON from {@code jsonFile} (UTF-8) and shrinks it by running {@code test}.
     */
    public ShrinkResult shrinkOnFailure(File jsonFile, ThrowingJsonConsumer test) {
        Objects.requireNonNull(jsonFile, "jsonFile");
        return shrinkOnFailure(jsonFile.toPath(), test);
    }

    /**
     * Shrinks a parsed Jackson {@link JsonNode} by running {@code test}.
     */
    public ShrinkResult shrinkOnFailure(JsonNode node, ThrowingJsonConsumer test) {
        Objects.requireNonNull(node, "node");
        Objects.requireNonNull(test, "test");
        return new ShrinkEngine(config).shrinkNodeWithConsumer(node, test);
    }

    // --- Static convenience overloads ---

    public static ShrinkResult shrink(String json, FailurePredicate predicate, ShrinkConfig config) {
        return create(config).shrink(json, predicate);
    }

    public static ShrinkResult shrink(Path jsonFile, FailurePredicate predicate, ShrinkConfig config) {
        return create(config).shrink(jsonFile, predicate);
    }

    public static ShrinkResult shrink(File jsonFile, FailurePredicate predicate, ShrinkConfig config) {
        return create(config).shrink(jsonFile, predicate);
    }

    public static ShrinkResult shrink(JsonNode node, FailurePredicate predicate, ShrinkConfig config) {
        return create(config).shrink(node, predicate);
    }

    public static ShrinkResult shrinkOnFailure(String json, ThrowingJsonConsumer test, ShrinkConfig config) {
        return create(config).shrinkOnFailure(json, test);
    }

    public static ShrinkResult shrinkOnFailure(Path jsonFile, ThrowingJsonConsumer test, ShrinkConfig config) {
        return create(config).shrinkOnFailure(jsonFile, test);
    }

    public static ShrinkResult shrinkOnFailure(File jsonFile, ThrowingJsonConsumer test, ShrinkConfig config) {
        return create(config).shrinkOnFailure(jsonFile, test);
    }

    public static ShrinkResult shrinkOnFailure(JsonNode node, ThrowingJsonConsumer test, ShrinkConfig config) {
        return create(config).shrinkOnFailure(node, test);
    }

    private static String readFile(Path jsonFile) {
        try {
            return Files.readString(jsonFile, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new JsonShrinkException("Failed to read JSON file: " + jsonFile, e);
        }
    }
}
