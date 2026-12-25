package io.github.adithyaneurallab.jsonshrinker.internal.strategy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.adithyaneurallab.jsonshrinker.internal.CandidateEvaluator;
import io.github.adithyaneurallab.jsonshrinker.internal.DeltaDebugger;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonPath;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonTreeNavigation;
import io.github.adithyaneurallab.jsonshrinker.internal.PathProtector;
import io.github.adithyaneurallab.jsonshrinker.internal.ShrinkStrategy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Recursively shrinks JSON arrays by deleting chunks and individual elements using delta debugging ({@code ddmin}),
 * while respecting protected array indices and wildcard path rules.
 */
public final class ArrayElementShrinkStrategy implements ShrinkStrategy {

    @Override
    public String name() {
        return "array-elements";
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

        if (current instanceof ArrayNode arr) {
            int originalSize = arr.size();
            List<Integer> removableIndices = new ArrayList<>();
            Set<Integer> fixedIndices = new HashSet<>();

            for (int i = 0; i < originalSize; i++) {
                if (pathProtector.canDeleteArrayElement(path, i)) {
                    removableIndices.add(i);
                } else {
                    fixedIndices.add(i);
                }
            }

            if (!removableIndices.isEmpty()) {
                ArrayNode snapshot = arr.deepCopy();
                AtomicBoolean reducedHere = new AtomicBoolean(false);

                DeltaDebugger.minimize(
                        removableIndices,
                        keptRemovable -> {
                            Set<Integer> keepSet = new HashSet<>(fixedIndices);
                            keepSet.addAll(keptRemovable);
                            ArrayNode rebuilt = JsonNodeFactory.instance.arrayNode(keepSet.size());
                            for (int i = 0; i < originalSize; i++) {
                                if (keepSet.contains(i)) {
                                    rebuilt.add(snapshot.get(i).deepCopy());
                                }
                            }
                            JsonNode candidate = JsonTreeNavigation.replaceAtPath(
                                    evaluator.getBestNode(), path, rebuilt);
                            boolean accepted = evaluator.tryCandidate(candidate, name());
                            if (accepted) {
                                reducedHere.set(true);
                            }
                            return accepted;
                        },
                        evaluator::isBudgetExhausted
                );

                if (reducedHere.get()) {
                    madeProgress = true;
                }
            }

            // Recurse into surviving array elements.
            JsonNode updated = JsonTreeNavigation.getAtPath(evaluator.getBestNode(), path);
            if (updated instanceof ArrayNode updatedArr) {
                int survivingSize = updatedArr.size();
                for (int i = 0; i < survivingSize; i++) {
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
        }

        return madeProgress;
    }
}
