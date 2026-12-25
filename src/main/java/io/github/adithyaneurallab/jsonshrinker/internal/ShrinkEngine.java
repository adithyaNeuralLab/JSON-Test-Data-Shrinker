package io.github.adithyaneurallab.jsonshrinker.internal;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.adithyaneurallab.jsonshrinker.FailurePredicate;
import io.github.adithyaneurallab.jsonshrinker.InvalidJsonException;
import io.github.adithyaneurallab.jsonshrinker.ShrinkConfig;
import io.github.adithyaneurallab.jsonshrinker.ShrinkResult;
import io.github.adithyaneurallab.jsonshrinker.ThrowingJsonConsumer;
import io.github.adithyaneurallab.jsonshrinker.internal.strategy.ArrayElementShrinkStrategy;
import io.github.adithyaneurallab.jsonshrinker.internal.strategy.BooleanShrinkStrategy;
import io.github.adithyaneurallab.jsonshrinker.internal.strategy.NumberShrinkStrategy;
import io.github.adithyaneurallab.jsonshrinker.internal.strategy.ObjectFieldShrinkStrategy;
import io.github.adithyaneurallab.jsonshrinker.internal.strategy.StringShrinkStrategy;
import io.github.adithyaneurallab.jsonshrinker.internal.strategy.StructureSimplificationStrategy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Orchestrates JSON parsing, initial validation, deterministic fixed-point shrinking across
 * configured strategies, and result construction.
 */
public final class ShrinkEngine {

    private final ShrinkConfig config;
    private final ObjectMapper mapper;
    private final PathProtector pathProtector;
    private final List<ShrinkStrategy> strategies;

    public ShrinkEngine(ShrinkConfig config) {
        this.config = config;
        this.mapper = config.getObjectMapper();
        this.pathProtector = new PathProtector(config.getProtectedPaths());
        this.strategies = buildStrategies(config);
    }

    public ShrinkResult shrinkWithPredicate(String json, String sourceLabel, FailurePredicate predicate) {
        JsonNode root = parseStrictJson(json, sourceLabel);
        try (CandidateEvaluator evaluator = new CandidateEvaluator(config, json, root)) {
            evaluator.verifyInitialPredicate(predicate);
            runFixedPointLoop(evaluator);
            return evaluator.buildResult();
        }
    }

    public ShrinkResult shrinkNodeWithPredicate(JsonNode node, FailurePredicate predicate) {
        String json = serializeInitialNode(node);
        try (CandidateEvaluator evaluator = new CandidateEvaluator(config, json, node)) {
            evaluator.verifyInitialPredicate(predicate);
            runFixedPointLoop(evaluator);
            return evaluator.buildResult();
        }
    }

    public ShrinkResult shrinkWithConsumer(String json, String sourceLabel, ThrowingJsonConsumer consumer) {
        JsonNode root = parseStrictJson(json, sourceLabel);
        try (CandidateEvaluator evaluator = new CandidateEvaluator(config, json, root)) {
            evaluator.verifyInitialConsumer(consumer);
            runFixedPointLoop(evaluator);
            return evaluator.buildResult();
        }
    }

    public ShrinkResult shrinkNodeWithConsumer(JsonNode node, ThrowingJsonConsumer consumer) {
        String json = serializeInitialNode(node);
        try (CandidateEvaluator evaluator = new CandidateEvaluator(config, json, node)) {
            evaluator.verifyInitialConsumer(consumer);
            runFixedPointLoop(evaluator);
            return evaluator.buildResult();
        }
    }

    private void runFixedPointLoop(CandidateEvaluator evaluator) {
        boolean madeProgress = true;
        while (madeProgress && !evaluator.isBudgetExhausted()) {
            madeProgress = false;
            for (ShrinkStrategy strategy : strategies) {
                if (evaluator.isBudgetExhausted()) {
                    break;
                }
                if (strategy.shrink(evaluator, pathProtector)) {
                    madeProgress = true;
                }
            }
        }
    }

    private List<ShrinkStrategy> buildStrategies(ShrinkConfig cfg) {
        List<ShrinkStrategy> list = new ArrayList<>();
        if (cfg.isShrinkObjects()) {
            list.add(new ObjectFieldShrinkStrategy());
        }
        if (cfg.isShrinkArrays()) {
            list.add(new ArrayElementShrinkStrategy());
        }
        if (cfg.isSimplifyStructures()) {
            list.add(new StructureSimplificationStrategy());
        }
        if (cfg.isShrinkStrings()) {
            list.add(new StringShrinkStrategy());
        }
        if (cfg.isShrinkNumbers()) {
            list.add(new NumberShrinkStrategy());
        }
        if (cfg.isShrinkBooleans()) {
            list.add(new BooleanShrinkStrategy());
        }
        return List.copyOf(list);
    }

    private JsonNode parseStrictJson(String json, String sourceLabel) {
        String prefix = sourceLabel != null ? "Invalid JSON in " + sourceLabel + ": " : "Invalid JSON input: ";
        if (json.isBlank()) {
            throw new InvalidJsonException(prefix + "input is empty or blank", 1, 1, null);
        }
        try (JsonParser parser = mapper.getFactory().createParser(json)) {
            JsonNode node = mapper.readTree(parser);
            if (node == null) {
                throw new InvalidJsonException(prefix + "no JSON value found", 1, 1, null);
            }
            // Reject trailing non-whitespace tokens after the root JSON value.
            if (parser.nextToken() != null) {
                JsonLocation loc = parser.currentLocation();
                int line = loc != null ? loc.getLineNr() : -1;
                int col = loc != null ? loc.getColumnNr() : -1;
                throw new InvalidJsonException(
                        prefix + "unexpected trailing content at line " + line + ", column " + col,
                        line,
                        col,
                        null
                );
            }
            return node;
        } catch (JsonProcessingException e) {
            JsonLocation loc = e.getLocation();
            int line = loc != null ? loc.getLineNr() : -1;
            int col = loc != null ? loc.getColumnNr() : -1;
            String locationInfo = line > 0 ? " (line " + line + ", column " + col + ")" : "";
            throw new InvalidJsonException(prefix + e.getOriginalMessage() + locationInfo, line, col, e);
        } catch (IOException e) {
            throw new InvalidJsonException(prefix + e.getMessage(), e);
        }
    }

    private String serializeInitialNode(JsonNode node) {
        try {
            return mapper.writeValueAsString(node);
        } catch (JsonProcessingException e) {
            throw new InvalidJsonException("Failed to serialize initial JsonNode: " + e.getOriginalMessage(), e);
        }
    }
}
