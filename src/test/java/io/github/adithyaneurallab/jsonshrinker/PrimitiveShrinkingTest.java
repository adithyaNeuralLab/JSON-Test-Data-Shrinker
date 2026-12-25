package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrimitiveShrinkingTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shrinksLongStringToExactTriggerSubstring() throws Exception {
        String padding = "x".repeat(200);
        String input = "{\"message\":\"" + padding + "BOOM" + padding + "\"}";

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return root.path("message").asText("").contains("BOOM");
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"message\":\"BOOM\"}", result.getMinimizedCompactJson());
    }

    @Test
    void simplifiesStringCharactersWhenMinimumLengthIsRequired() throws Exception {
        String input = "{\"token\":\"XyZ987654321!@#$%\"}";

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            JsonNode token = root.path("token");
            return token.isTextual() && token.asText().length() >= 5;
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"token\":\"00000\"}", result.getMinimizedCompactJson());

        // When only lowercase letters are allowed, characters simplify to 'a'.
        String alphaInput = "{\"code\":\"zyxwvutsrq\"}";
        ShrinkResult alphaResult = JsonShrinker.create().shrink(alphaInput, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            String code = root.path("code").asText("");
            return code.length() >= 5 && code.matches("[a-z]+");
        });
        assertEquals("{\"code\":\"aaaaa\"}", alphaResult.getMinimizedCompactJson());
    }

    @Test
    void handlesUnicodeSurrogatePairsSafelyDuringStringShrinking() throws Exception {
        String input = "{\"text\":\"😀😃😄TRIGGER😁😆😅\"}";

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return root.path("text").asText("").contains("TRIGGER");
        });

        assertEquals("{\"text\":\"TRIGGER\"}", result.getMinimizedCompactJson());
    }

    @Test
    void binarySearchesPositiveIntegerTowardZero() throws Exception {
        String input = "{\"count\":1000000}";

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            JsonNode count = root.path("count");
            return count.isIntegralNumber() && count.longValue() >= 42;
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"count\":42}", result.getMinimizedCompactJson());
        assertTrue(result.getEvaluations() < 40,
                "Expected binary search evaluations, got: " + result.getEvaluations());
    }

    @Test
    void binarySearchesNegativeIntegerTowardZero() throws Exception {
        String input = "{\"offset\":-500000}";

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            JsonNode offset = root.path("offset");
            return offset.isIntegralNumber() && offset.longValue() <= -50;
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"offset\":-50}", result.getMinimizedCompactJson());
    }

    @Test
    void reducesNegativeIntegerToPositiveWhenOnlyMagnitudeMatters() throws Exception {
        String input = "{\"delta\":-1000}";

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            JsonNode delta = root.path("delta");
            return delta.isIntegralNumber() && Math.abs(delta.longValue()) >= 10;
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"delta\":10}", result.getMinimizedCompactJson());
    }

    @Test
    void reducesDecimalToIntegerOrSimplerFraction() throws Exception {
        // Case 1: Decimal can be truncated to an integer and shrunk to 10.
        String input1 = "{\"price\":9876.54321}";
        ShrinkResult res1 = JsonShrinker.create().shrink(input1, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            JsonNode price = root.path("price");
            return price.isNumber() && price.doubleValue() >= 10.0;
        });
        assertEquals("{\"price\":10}", res1.getMinimizedCompactJson());

        // Case 2: Fractional precision is required (bug occurs strictly between 3.1 and 3.2).
        String input2 = "{\"ratio\":3.1415926535}";
        ShrinkResult res2 = JsonShrinker.create().shrink(input2, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            JsonNode ratio = root.path("ratio");
            return ratio.isNumber() && ratio.doubleValue() > 3.1 && ratio.doubleValue() < 3.2;
        });
        double finalRatio = res2.getMinimizedNode().path("ratio").doubleValue();
        assertTrue(finalRatio > 3.1 && finalRatio < 3.2);
        assertTrue(res2.getFinalCompactSize() < res2.getOriginalCompactSize());
    }

    @Test
    void simplifiesBooleanWhenNullNotAccepted() throws Exception {
        String input = "{\"enabled\":false}";

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return root.path("enabled").isBoolean();
        });

        assertEquals("{\"enabled\":true}", result.getMinimizedCompactJson());
    }
}
