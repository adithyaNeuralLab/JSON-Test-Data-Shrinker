package io.github.adithyaneurallab.jsonshrinker.internal.strategy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.BigIntegerNode;
import com.fasterxml.jackson.databind.node.DecimalNode;
import com.fasterxml.jackson.databind.node.DoubleNode;
import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.LongNode;
import com.fasterxml.jackson.databind.node.NumericNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.adithyaneurallab.jsonshrinker.internal.CandidateEvaluator;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonPath;
import io.github.adithyaneurallab.jsonshrinker.internal.JsonTreeNavigation;
import io.github.adithyaneurallab.jsonshrinker.internal.PathProtector;
import io.github.adithyaneurallab.jsonshrinker.internal.ShrinkStrategy;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Reduces JSON numbers toward simpler values such as {@code 0} using binary search for integers
 * and scale/magnitude reduction for floating-point and decimal numbers.
 */
public final class NumberShrinkStrategy implements ShrinkStrategy {

    private static final BigInteger INT_MIN = BigInteger.valueOf(Integer.MIN_VALUE);
    private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);
    private static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    private static final int MAX_DECIMAL_BINARY_STEPS = 24;

    @Override
    public String name() {
        return "numbers";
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

        if (current instanceof NumericNode numericNode) {
            if (numericNode.isIntegralNumber()) {
                return shrinkIntegral(path, numericNode.bigIntegerValue(), evaluator);
            }
            return shrinkDecimal(path, numericNode.decimalValue(), evaluator);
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

    private boolean shrinkIntegral(JsonPath path, BigInteger initial, CandidateEvaluator evaluator) {
        if (initial.equals(BigInteger.ZERO)) {
            return false;
        }

        boolean madeProgress = false;
        BigInteger best = initial;

        // 1. Try 0 first.
        if (tryNumber(path, IntNode.valueOf(0), evaluator)) {
            return true;
        }

        // 2. If negative, try flipping to positive (removes '-' sign).
        if (best.signum() < 0) {
            BigInteger negated = best.negate();
            if (tryNumber(path, toIntegralNode(negated), evaluator)) {
                best = negated;
                madeProgress = true;
            }
        }

        // 3. Try 1 (or -1 if still negative).
        BigInteger unit = best.signum() > 0 ? BigInteger.ONE : BigInteger.ONE.negate();
        if (!best.equals(unit) && tryNumber(path, toIntegralNode(unit), evaluator)) {
            return true;
        }

        // 4. Binary search between 0 and best toward 0.
        BigInteger low = BigInteger.ZERO;
        BigInteger high = best;
        while (high.subtract(low).abs().compareTo(BigInteger.ONE) > 0 && !evaluator.isBudgetExhausted()) {
            BigInteger mid = low.add(high).divide(BigInteger.TWO);
            if (mid.equals(low) || mid.equals(high)) {
                break;
            }
            if (tryNumber(path, toIntegralNode(mid), evaluator)) {
                high = mid;
                madeProgress = true;
            } else {
                low = mid;
            }
        }

        return madeProgress;
    }

    private boolean shrinkDecimal(JsonPath path, BigDecimal initial, CandidateEvaluator evaluator) {
        BigDecimal best = normalizeDecimal(initial);
        boolean madeProgress = false;

        // 1. Try integer 0, then 0.0.
        if (tryNumber(path, IntNode.valueOf(0), evaluator)) {
            return true;
        }
        if (best.compareTo(BigDecimal.ZERO) != 0 && tryNumber(path, DoubleNode.valueOf(0.0), evaluator)) {
            return true;
        }

        // 2. Try positive counterpart if negative.
        if (best.signum() < 0) {
            BigDecimal negated = best.negate();
            if (tryNumber(path, toDecimalNode(negated), evaluator)) {
                best = negated;
                madeProgress = true;
            }
        }

        // 3. Try integer 1 or -1.
        BigInteger unit = best.signum() >= 0 ? BigInteger.ONE : BigInteger.ONE.negate();
        if (tryNumber(path, toIntegralNode(unit), evaluator)) {
            return true;
        }

        // 4. Try truncating fractional digits to an integer; if accepted, run full integer binary search.
        BigInteger truncated = best.toBigInteger();
        if (tryNumber(path, toIntegralNode(truncated), evaluator)) {
            shrinkIntegral(path, truncated, evaluator);
            return true;
        }

        // 5. Reduce fractional scale (decimal places) toward 0.
        int scale = best.scale();
        if (scale > 1) {
            int lowScale = 0;
            int highScale = scale;
            while (lowScale + 1 < highScale && !evaluator.isBudgetExhausted()) {
                int midScale = (lowScale + highScale) / 2;
                BigDecimal rounded = normalizeDecimal(best.setScale(midScale, RoundingMode.DOWN));
                if (tryNumber(path, toDecimalNode(rounded), evaluator)) {
                    best = rounded;
                    highScale = midScale;
                    madeProgress = true;
                } else {
                    lowScale = midScale;
                }
            }
            // Check one scale smaller than highScale if not yet tried.
            if (highScale > 1 && !evaluator.isBudgetExhausted()) {
                BigDecimal rounded = normalizeDecimal(best.setScale(highScale - 1, RoundingMode.DOWN));
                if (tryNumber(path, toDecimalNode(rounded), evaluator)) {
                    best = rounded;
                    madeProgress = true;
                }
            }
        }

        // 6. Binary search decimal magnitude toward 0 at the current scale.
        int activeScale = Math.max(0, best.scale());
        BigDecimal low = BigDecimal.ZERO;
        BigDecimal high = best;
        for (int step = 0; step < MAX_DECIMAL_BINARY_STEPS && !evaluator.isBudgetExhausted(); step++) {
            BigDecimal mid = normalizeDecimal(low.add(high).divide(TWO, activeScale, RoundingMode.DOWN));
            if (mid.compareTo(low) == 0 || mid.compareTo(high) == 0) {
                break;
            }
            if (tryNumber(path, toDecimalNode(mid), evaluator)) {
                high = mid;
                madeProgress = true;
            } else {
                low = mid;
            }
        }

        return madeProgress;
    }

    private static BigDecimal normalizeDecimal(BigDecimal value) {
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0, RoundingMode.UNNECESSARY);
        }
        return stripped;
    }

    private static JsonNode toIntegralNode(BigInteger value) {
        if (value.compareTo(INT_MIN) >= 0 && value.compareTo(INT_MAX) <= 0) {
            return IntNode.valueOf(value.intValueExact());
        }
        if (value.compareTo(LONG_MIN) >= 0 && value.compareTo(LONG_MAX) <= 0) {
            return LongNode.valueOf(value.longValueExact());
        }
        return BigIntegerNode.valueOf(value);
    }

    private static JsonNode toDecimalNode(BigDecimal value) {
        BigDecimal normalized = normalizeDecimal(value);
        if (normalized.scale() <= 0) {
            return toIntegralNode(normalized.toBigIntegerExact());
        }
        return DecimalNode.valueOf(normalized);
    }

    private boolean tryNumber(JsonPath path, JsonNode numberNode, CandidateEvaluator evaluator) {
        JsonNode candidate = JsonTreeNavigation.replaceAtPath(evaluator.getBestNode(), path, numberNode);
        return evaluator.tryCandidate(candidate, name());
    }
}
