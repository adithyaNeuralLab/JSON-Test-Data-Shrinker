package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BudgetCachingAndDeterminismTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void stopsWhenEvaluationBudgetExhausted() {
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        for (int i = 0; i < 30; i++) {
            root.put("field_" + i, "some-long-value-" + i);
        }
        root.put("target", 99999);

        ShrinkConfig config = ShrinkConfig.builder()
                .maxEvaluations(6)
                .build();

        ShrinkResult result = JsonShrinker.shrink(root, candidate -> {
            JsonNode n = MAPPER.readTree(candidate);
            return n.path("target").asInt(0) >= 500;
        }, config);

        assertEquals(StopReason.EVALUATION_BUDGET_EXHAUSTED, result.getStopReason());
        assertTrue(result.isExhaustedBudget());
        assertFalse(result.isReachedLocalMinimum());
        assertEquals(6, result.getEvaluations());
    }

    @Test
    void stopsWhenTimeBudgetExhausted() {
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        for (int i = 0; i < 25; i++) {
            root.put("k" + i, "value_" + i);
        }
        root.put("target", 5000);

        ShrinkConfig config = ShrinkConfig.builder()
                .timeout(Duration.ofMillis(70))
                .maxEvaluations(10_000)
                .build();

        ShrinkResult result = JsonShrinker.shrink(root, candidate -> {
            Thread.sleep(20);
            JsonNode n = MAPPER.readTree(candidate);
            return n.path("target").asInt(0) >= 100;
        }, config);

        assertEquals(StopReason.TIME_BUDGET_EXHAUSTED, result.getStopReason());
        assertTrue(result.isExhaustedBudget());
        assertFalse(result.isReachedLocalMinimum());
    }

    @Test
    void cachingPreventsDuplicatePredicateEvaluations() {
        String input = """
                {
                  "a": "hello",
                  "b": [1, 2, 3],
                  "c": {"nested": true, "keep": 42}
                }
                """;

        Set<String> seenByPredicate = new HashSet<>();
        AtomicInteger duplicatesSeenByPredicate = new AtomicInteger();

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            if (!seenByPredicate.add(candidate)) {
                duplicatesSeenByPredicate.incrementAndGet();
            }
            JsonNode n = MAPPER.readTree(candidate);
            return n.path("c").path("keep").asInt(0) == 42 && n.has("a");
        });

        assertEquals(0, duplicatesSeenByPredicate.get(), "Cache should prevent duplicate predicate calls");
        assertTrue(result.getCacheHits() > 0, "Expected at least one cache hit across passes/strategies");
        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
    }

    @Test
    void executionIsFullyDeterministic() {
        String input = """
                {
                  "alpha": [10, 20, 30, 40, 50, 60],
                  "beta": {"x": "long-irrelevant-text", "y": 12345},
                  "gamma": "prefix-ERR-suffix",
                  "delta": -9876
                }
                """;

        FailurePredicate predicate = candidate -> {
            JsonNode n = MAPPER.readTree(candidate);
            return n.path("gamma").asText("").contains("ERR") && n.path("delta").asInt(0) <= -5;
        };

        ShrinkResult run1 = JsonShrinker.create().shrink(input, predicate);
        ShrinkResult run2 = JsonShrinker.create().shrink(input, predicate);

        assertEquals(run1.getMinimizedCompactJson(), run2.getMinimizedCompactJson());
        assertEquals(run1.getEvaluations(), run2.getEvaluations());
        assertEquals(run1.getCacheHits(), run2.getCacheHits());
        assertEquals(run1.getAcceptedShrinks(), run2.getAcceptedShrinks());
        assertEquals(run1.getStopReason(), run2.getStopReason());
    }

    @Test
    void progressListenerReceivesStartImprovementsAndCompleteEvents() {
        String input = "{\"a\":\"drop\",\"b\":\"drop\",\"c\":9999}";
        List<ShrinkProgress> events = new ArrayList<>();

        ShrinkConfig config = ShrinkConfig.builder()
                .progressListener(events::add)
                .build();

        ShrinkResult result = JsonShrinker.shrink(input, candidate -> {
            JsonNode n = MAPPER.readTree(candidate);
            return n.path("c").asInt(0) >= 7;
        }, config);

        assertTrue(events.size() >= 3);
        assertEquals("start", events.get(0).phase());
        assertEquals("complete", events.get(events.size() - 1).phase());
        assertEquals(result.getMinimizedCompactJson(), events.get(events.size() - 1).currentBestJson());

        // Compact size must be monotonically non-increasing across progress callbacks.
        for (int i = 1; i < events.size(); i++) {
            assertTrue(events.get(i).currentSize() <= events.get(i - 1).currentSize());
        }
    }

    @Test
    void endToEndCheckoutDiscountBugExample() {
        String failingOrderJson = """
                {
                  "orderId": "ORD-2026-99412",
                  "createdAt": "2026-12-25T14:22:10Z",
                  "customer": {
                    "id": "cust-8821",
                    "name": "Adithya",
                    "loyaltyTier": "GOLD",
                    "address": {
                      "street": "123 Market St",
                      "city": "Bengaluru",
                      "country": "IN"
                    }
                  },
                  "currency": "USD",
                  "items": [
                    {"sku": "BOOK-01", "title": "Clean Architecture", "qty": 1, "unitPrice": 35.00},
                    {"sku": "MUG-02", "title": "Coffee Mug", "qty": 2, "unitPrice": 12.50},
                    {"sku": "GIFT-03", "title": "Promo Voucher", "qty": 1, "unitPrice": -500.00},
                    {"sku": "PEN-04", "title": "Gel Pen", "qty": 5, "unitPrice": 2.00}
                  ],
                  "notes": "Deliver between 9 AM and 5 PM"
                }
                """;

        ThrowingJsonConsumer checkoutValidator = json -> {
            JsonNode order = MAPPER.readTree(json);
            if (!order.has("currency")) {
                throw new NullPointerException("currency is required");
            }
            double total = 0.0;
            for (JsonNode item : order.path("items")) {
                total += item.path("qty").asInt(1) * item.path("unitPrice").asDouble(0.0);
            }
            if (total < 0.0) {
                throw new IllegalStateException("Order total became negative: " + total);
            }
        };

        ShrinkConfig config = ShrinkConfig.builder()
                .failureMatcher(FailureMatcher.exceptionTypeAndMessageContains(
                        IllegalStateException.class, "Order total became negative"))
                .protectPath("$.currency")
                .build();

        ShrinkResult result = JsonShrinker.shrinkOnFailure(failingOrderJson, checkoutValidator, config);

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"currency\":\"USD\",\"items\":[{\"unitPrice\":-1}]}", result.getMinimizedCompactJson());
        assertTrue(result.getCompactSizeReductionPercent() > 90.0);
    }
}
