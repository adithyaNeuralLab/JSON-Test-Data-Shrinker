package io.github.adithyaneurallab.jsonshrinker.internal.strategy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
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
 * Simplifies JSON boolean literals by replacing {@code false} (5 bytes) with {@code true} (4 bytes)
 * when the target failure still reproduces.
 */
public final class BooleanShrinkStrategy implements ShrinkStrategy {

    @Override
    public String name() {
        return "booleans";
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

        if (current instanceof BooleanNode boolNode) {
            if (!boolNode.booleanValue()) {
                JsonNode candidate = JsonTreeNavigation.replaceAtPath(
                        evaluator.getBestNode(), path, BooleanNode.TRUE);
                return evaluator.tryCandidate(candidate, name());
            }
            return false;
        } else if (current instanceof ObjectNode obj) {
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
}
