package io.github.adithyaneurallab.jsonshrinker.internal.strategy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import io.github.adithyaneurallab.jsonshrinker.internal.CandidateEvaluator;
import io.github.adithyaneurallab.jsonshrinker.internal.DeltaDebugger;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonPath;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonTreeNavigation;
import io.github.adithyaneurallab.jsonshrinker.internal.PathProtector;
import io.github.adithyaneurallab.jsonshrinker.internal.ShrinkStrategy;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shrinks JSON string values by trying empty and single-character strings, applying delta debugging
 * ({@code ddmin}) over Unicode code points to remove large substrings first, and simplifying
 * remaining characters toward simpler ASCII characters.
 */
public final class StringShrinkStrategy implements ShrinkStrategy {

    @Override
    public String name() {
        return "strings";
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

        if (current instanceof TextNode textNode) {
            return shrinkString(path, textNode.textValue(), evaluator);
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

    private boolean shrinkString(JsonPath path, String initial, CandidateEvaluator evaluator) {
        if (initial.isEmpty()) {
            return false;
        }

        boolean madeProgress = false;

        // 1. Try empty string immediately.
        if (tryString(path, "", evaluator)) {
            return true;
        }

        int[] codePoints = initial.codePoints().toArray();

        // 2. Try minimal 1-character candidates before chunked ddmin.
        if (codePoints.length > 1) {
            if (tryString(path, "a", evaluator)
                    || tryString(path, "0", evaluator)
                    || tryString(path, new String(codePoints, 0, 1), evaluator)
                    || tryString(path, new String(codePoints, codePoints.length - 1, 1), evaluator)) {
                madeProgress = true;
            }
        }

        // 3. Re-read string and apply delta debugging over code points if still > 1 char.
        String current = readCurrentString(path, evaluator);
        if (current == null || current.isEmpty() || evaluator.isBudgetExhausted()) {
            return madeProgress;
        }

        int[] currentCps = current.codePoints().toArray();
        if (currentCps.length > 1) {
            List<Integer> indices = new ArrayList<>(currentCps.length);
            for (int i = 0; i < currentCps.length; i++) {
                indices.add(i);
            }
            AtomicBoolean ddminReduced = new AtomicBoolean(false);
            DeltaDebugger.minimize(
                    indices,
                    keptIndices -> {
                        String candidate = buildFromIndices(currentCps, keptIndices);
                        boolean accepted = tryString(path, candidate, evaluator);
                        if (accepted) {
                            ddminReduced.set(true);
                        }
                        return accepted;
                    },
                    evaluator::isBudgetExhausted
            );
            if (ddminReduced.get()) {
                madeProgress = true;
            }
        }

        // 4. Simplify characters toward simpler ASCII while preserving strict ordering.
        current = readCurrentString(path, evaluator);
        if (current == null || current.isEmpty() || evaluator.isBudgetExhausted()) {
            return madeProgress;
        }
        int[] finalCps = current.codePoints().toArray();

        // Bulk simplification: try replacing all characters with 'a' or '0' in one step.
        if (finalCps.length > 1) {
            String allA = "a".repeat(finalCps.length);
            if (!allA.equals(current) && tryString(path, allA, evaluator)) {
                return true;
            }
            String allZero = "0".repeat(finalCps.length);
            if (!allZero.equals(current) && tryString(path, allZero, evaluator)) {
                return true;
            }
        }

        for (int i = 0; i < finalCps.length && !evaluator.isBudgetExhausted(); i++) {
            int originalCp = finalCps[i];
            int simplifiedCp = targetSimplerCodePoint(originalCp);
            if (simplifiedCp != originalCp) {
                finalCps[i] = simplifiedCp;
                String candidate = new String(finalCps, 0, finalCps.length);
                if (tryString(path, candidate, evaluator)) {
                    madeProgress = true;
                } else {
                    finalCps[i] = originalCp;
                }
            }
        }

        return madeProgress;
    }

    private static int targetSimplerCodePoint(int cp) {
        if (cp > 'a' || cp > 0x7F) {
            return 'a';
        }
        if (cp >= 'B' && cp <= 'Z') {
            return 'A';
        }
        if (cp >= '1' && cp <= '9') {
            return '0';
        }
        return cp;
    }

    private static String buildFromIndices(int[] codePoints, List<Integer> keptIndices) {
        StringBuilder sb = new StringBuilder(keptIndices.size());
        for (int idx : keptIndices) {
            sb.appendCodePoint(codePoints[idx]);
        }
        return sb.toString();
    }

    private static String readCurrentString(JsonPath path, CandidateEvaluator evaluator) {
        JsonNode node = JsonTreeNavigation.getAtPath(evaluator.getBestNode(), path);
        return node instanceof TextNode tn ? tn.textValue() : null;
    }

    private boolean tryString(JsonPath path, String value, CandidateEvaluator evaluator) {
        JsonNode candidate = JsonTreeNavigation.replaceAtPath(
                evaluator.getBestNode(), path, TextNode.valueOf(value));
        return evaluator.tryCandidate(candidate, name());
    }
}
