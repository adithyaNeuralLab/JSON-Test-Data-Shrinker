package io.github.adithyaneurallab.jsonshrinker.internal.strategy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.adithyaneurallab.jsonshrinker.internal.CandidateEvaluator;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonPath;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonTreeNavigation;
import io.github.adithyaneurallab.jsonshrinker.internal.PathProtector;
import io.github.adithyaneurallab.jsonshrinker.internal.ShrinkStrategy;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Simplifies nested JSON structures by emptying containers ({@code {}}, {@code []}),
 * replacing removable nodes with {@code null}, and hoisting/unwrapping nested child values
 * to flatten unnecessary nesting.
 */
public final class StructureSimplificationStrategy implements ShrinkStrategy {

    private static final int MAX_HOIST_CANDIDATES = 16;

    @Override
    public String name() {
        return "structure";
    }

    @Override
    public boolean shrink(CandidateEvaluator evaluator, PathProtector pathProtector) {
        return visit(JsonPath.ROOT, evaluator, pathProtector);
    }

    private boolean visit(JsonPath path, CandidateEvaluator evaluator, PathProtector pathProtector) {
        if (evaluator.isBudgetExhausted() || pathProtector.isProtected(path)) {
            return false;
        }
        JsonNode current = JsonTreeNavigation.getAtPath(evaluator.getBestNode(), path);
        if (current == null) {
            return false;
        }

        boolean madeProgress = false;

        if (pathProtector.canDeleteOrReplaceNode(path)) {
            if (trySimplifyNode(path, current, evaluator)) {
                madeProgress = true;
                // Re-read what now sits at this path; if it was unwrapped into a smaller container,
                // keep simplifying at the same path before descending.
                current = JsonTreeNavigation.getAtPath(evaluator.getBestNode(), path);
                if (current == null || evaluator.isBudgetExhausted()) {
                    return true;
                }
            }
        }

        if (current instanceof ObjectNode obj) {
            List<String> fields = new ArrayList<>(obj.size());
            Iterator<String> it = obj.fieldNames();
            while (it.hasNext()) {
                fields.add(it.next());
            }
            for (String field : fields) {
                if (evaluator.isBudgetExhausted()) {
                    break;
                }
                if (visit(path.field(field), evaluator, pathProtector)) {
                    madeProgress = true;
                }
            }
        } else if (current instanceof ArrayNode arr) {
            int size = arr.size();
            for (int i = 0; i < size; i++) {
                if (evaluator.isBudgetExhausted()) {
                    break;
                }
                JsonNode latest = JsonTreeNavigation.getAtPath(evaluator.getBestNode(), path);
                if (!(latest instanceof ArrayNode) || i >= latest.size()) {
                    break;
                }
                if (visit(path.index(i), evaluator, pathProtector)) {
                    madeProgress = true;
                }
            }
        }

        return madeProgress;
    }

    private boolean trySimplifyNode(JsonPath path, JsonNode current, CandidateEvaluator evaluator) {
        if (current instanceof ObjectNode obj) {
            if (!obj.isEmpty()) {
                if (tryReplace(path, JsonNodeFactory.instance.objectNode(), evaluator)) {
                    return true;
                }
                if (tryReplace(path, NullNode.getInstance(), evaluator)) {
                    return true;
                }
                // Try unwrapping/hoisting child values in deterministic field order.
                int tried = 0;
                Iterator<JsonNode> values = obj.elements();
                while (values.hasNext() && tried < MAX_HOIST_CANDIDATES && !evaluator.isBudgetExhausted()) {
                    JsonNode child = values.next();
                    tried++;
                    if (tryReplace(path, child, evaluator)) {
                        return true;
                    }
                }
            }
            return false;
        }

        if (current instanceof ArrayNode arr) {
            if (!arr.isEmpty()) {
                if (tryReplace(path, JsonNodeFactory.instance.arrayNode(), evaluator)) {
                    return true;
                }
                if (tryReplace(path, NullNode.getInstance(), evaluator)) {
                    return true;
                }
                // Try unwrapping/hoisting an element in place of the array.
                int limit = Math.min(arr.size(), MAX_HOIST_CANDIDATES);
                for (int i = 0; i < limit && !evaluator.isBudgetExhausted(); i++) {
                    if (tryReplace(path, arr.get(i), evaluator)) {
                        return true;
                    }
                }
            }
            return false;
        }

        if (!current.isNull()) {
            return tryReplace(path, NullNode.getInstance(), evaluator);
        }

        return false;
    }

    private boolean tryReplace(JsonPath path, JsonNode replacement, CandidateEvaluator evaluator) {
        JsonNode candidate = JsonTreeNavigation.replaceAtPath(evaluator.getBestNode(), path, replacement);
        return evaluator.tryCandidate(candidate, name());
    }
}
