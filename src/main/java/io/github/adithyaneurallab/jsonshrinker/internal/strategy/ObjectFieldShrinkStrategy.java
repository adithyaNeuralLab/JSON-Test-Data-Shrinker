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
 * Recursively shrinks JSON objects by removing fields using delta debugging ({@code ddmin}),
 * testing large field removals first and preserving protected paths and original field ordering.
 */
public final class ObjectFieldShrinkStrategy implements ShrinkStrategy {

    @Override
    public String name() {
        return "object-fields";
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

        if (current instanceof ObjectNode obj) {
            List<String> allFields = collectFieldNames(obj);
            List<String> removableFields = new ArrayList<>();
            Set<String> fixedFields = new HashSet<>();

            for (String field : allFields) {
                if (pathProtector.canDeleteOrReplaceNode(path.field(field))) {
                    removableFields.add(field);
                } else {
                    fixedFields.add(field);
                }
            }

            if (!removableFields.isEmpty()) {
                ObjectNode snapshot = obj.deepCopy();
                AtomicBoolean reducedHere = new AtomicBoolean(false);

                DeltaDebugger.minimize(
                        removableFields,
                        keptRemovable -> {
                            Set<String> keepSet = new HashSet<>(fixedFields);
                            keepSet.addAll(keptRemovable);
                            ObjectNode rebuilt = JsonNodeFactory.instance.objectNode();
                            for (String field : allFields) {
                                if (keepSet.contains(field)) {
                                    rebuilt.set(field, snapshot.get(field).deepCopy());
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

            // Recurse into surviving fields in deterministic order.
            JsonNode updated = JsonTreeNavigation.getAtPath(evaluator.getBestNode(), path);
            if (updated instanceof ObjectNode updatedObj) {
                for (String field : collectFieldNames(updatedObj)) {
                    if (evaluator.isBudgetExhausted()) {
                        break;
                    }
                    if (visit(path.field(field), evaluator, pathProtector)) {
                        madeProgress = true;
                    }
                }
            }
        } else if (current instanceof ArrayNode arr) {
            int size = arr.size();
            for (int i = 0; i < size; i++) {
                if (evaluator.isBudgetExhausted()) {
                    break;
                }
                JsonNode latestArr = JsonTreeNavigation.getAtPath(evaluator.getBestNode(), path);
                if (!(latestArr instanceof ArrayNode) || i >= latestArr.size()) {
                    break;
                }
                if (visit(path.index(i), evaluator, pathProtector)) {
                    madeProgress = true;
                }
            }
        }

        return madeProgress;
    }

    private static List<String> collectFieldNames(ObjectNode obj) {
        List<String> fields = new ArrayList<>(obj.size());
        Iterator<String> it = obj.fieldNames();
        while (it.hasNext()) {
            fields.add(it.next());
        }
        return fields;
    }
}
