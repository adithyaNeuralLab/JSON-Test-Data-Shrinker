package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProtectedPathsAndConstraintsTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void preservesProtectedNestedFieldsAndQuotedKeys() throws Exception {
        String input = """
                {
                  "schemaVersion": "2.1.0",
                  "meta.source": "checkout-api",
                  "noise": "remove me",
                  "user": {
                    "id": "usr-777",
                    "name": "Alice",
                    "email": "alice@example.com"
                  },
                  "amount": 5000
                }
                """;

        ShrinkConfig config = ShrinkConfig.builder()
                .protectPath("$.schemaVersion")
                .protectPath("$['meta.source']")
                .protectPath("$.user.id")
                .build();

        ShrinkResult result = JsonShrinker.shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return root.path("amount").asInt(0) >= 100;
        }, config);

        JsonNode out = result.getMinimizedNode();
        assertEquals("2.1.0", out.path("schemaVersion").asText());
        assertEquals("checkout-api", out.path("meta.source").asText());
        assertEquals("usr-777", out.path("user").path("id").asText());
        assertEquals(1, out.path("user").size());
        assertEquals(100, out.path("amount").asInt());
        assertEquals(4, out.size());
    }

    @Test
    void preservesExactArrayIndexWithoutShifting() throws Exception {
        String input = """
                {
                  "items": [
                    {"name": "zero", "extra": "drop-me"},
                    {"name": "one", "extra": "keep-this-whole-element"},
                    {"name": "two", "extra": "drop-element"}
                  ],
                  "trigger": 999
                }
                """;

        ShrinkConfig config = ShrinkConfig.builder()
                .protectPath("$.items[1]")
                .build();

        ShrinkResult result = JsonShrinker.shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return root.path("trigger").asInt(0) >= 10;
        }, config);

        JsonNode items = result.getMinimizedNode().path("items");
        assertEquals(2, items.size());
        // Element 0 cannot be deleted (would shift element 1 to index 0), but can be simplified.
        // Element 1 must remain completely untouched at index 1.
        assertEquals("one", items.get(1).path("name").asText());
        assertEquals("keep-this-whole-element", items.get(1).path("extra").asText());
        assertEquals(10, result.getMinimizedNode().path("trigger").asInt());
    }

    @Test
    void wildcardFieldProtectionAllowsDroppingElementsWhileKeepingProtectedFieldOnSurvivors() throws Exception {
        String input = """
                {
                  "items": [
                    {"id": "item-1", "desc": "unused", "qty": 1},
                    {"id": "item-2", "desc": "unused", "qty": -50},
                    {"id": "item-3", "desc": "unused", "qty": 3}
                  ]
                }
                """;

        ShrinkConfig config = ShrinkConfig.builder()
                .protectPath("$.items[*].id")
                .build();

        ShrinkResult result = JsonShrinker.shrink(input, candidate -> {
            JsonNode arr = MAPPER.readTree(candidate).path("items");
            for (JsonNode el : arr) {
                if (el.path("qty").asInt(0) < 0) {
                    return true;
                }
            }
            return false;
        }, config);

        JsonNode items = result.getMinimizedNode().path("items");
        assertEquals(1, items.size());
        assertEquals("item-2", items.get(0).path("id").asText());
        assertEquals(-1, items.get(0).path("qty").asInt());
        assertEquals(2, items.get(0).size());
    }

    @Test
    void enforcesUserDefinedNodeAndJsonConstraintsBeforeInvokingPredicate() throws Exception {
        String input = """
                {
                  "type": "ORDER",
                  "items": [10, 20, 30, 40, 50],
                  "discount": 999
                }
                """;

        AtomicInteger invalidCandidatesSeenByPredicate = new AtomicInteger();

        ShrinkConfig config = ShrinkConfig.builder()
                .constraint(node -> "ORDER".equals(node.path("type").asText()))
                .constraint(node -> node.path("items").isArray() && node.path("items").size() >= 2)
                .jsonConstraint(raw -> raw.contains("\"discount\""))
                .build();

        ShrinkResult result = JsonShrinker.shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            if (!"ORDER".equals(root.path("type").asText())
                    || root.path("items").size() < 2
                    || !root.has("discount")) {
                invalidCandidatesSeenByPredicate.incrementAndGet();
            }
            return root.path("discount").asInt(0) >= 50;
        }, config);

        assertEquals(0, invalidCandidatesSeenByPredicate.get());
        assertTrue(result.getConstraintViolations() > 0);
        assertEquals("ORDER", result.getMinimizedNode().path("type").asText());
        assertEquals(2, result.getMinimizedNode().path("items").size());
        assertEquals(50, result.getMinimizedNode().path("discount").asInt());
    }

    @Test
    void rejectsMalformedProtectedPath() {
        ShrinkConfig badConfig = ShrinkConfig.builder()
                .protectPath("items[0]") // missing leading '$'
                .build();

        assertThrows(IllegalArgumentException.class, () ->
                JsonShrinker.shrink("{\"items\":[1]}", c -> true, badConfig));
    }
}
