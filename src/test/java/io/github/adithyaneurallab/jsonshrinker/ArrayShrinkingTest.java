package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArrayShrinkingTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void deltaDebuggingQuicklyIsolatesSingleFailingElementInLargeArray() throws Exception {
        ArrayNode items = JsonNodeFactory.instance.arrayNode();
        for (int i = 0; i < 200; i++) {
            items.add(i == 137 ? -9999 : i + 1);
        }
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.set("values", items);

        ShrinkResult result = JsonShrinker.create().shrink(root, candidate -> {
            JsonNode node = MAPPER.readTree(candidate);
            JsonNode arr = node.path("values");
            if (!arr.isArray()) {
                return false;
            }
            for (JsonNode el : arr) {
                if (el.isNumber() && el.intValue() < 0) {
                    return true;
                }
            }
            return false;
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("{\"values\":[-1]}", result.getMinimizedCompactJson());
        // Delta debugging should take far fewer evaluations than linear 200-element scan.
        assertTrue(result.getEvaluations() < 60,
                "Expected logarithmic ddmin evaluations, got: " + result.getEvaluations());
    }

    @Test
    void deltaDebuggingIsolatesInteractingPairOfArrayElements() throws Exception {
        ArrayNode orders = JsonNodeFactory.instance.arrayNode();
        for (int i = 0; i < 40; i++) {
            ObjectNode order = JsonNodeFactory.instance.objectNode();
            order.put("id", (i == 7 || i == 31) ? "DUP-999" : "ORD-" + i);
            order.put("description", "Irrelevant order description #" + i);
            order.put("amount", i * 10);
            orders.add(order);
        }
        ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.set("orders", orders);

        // Bug: duplicate order IDs in the orders array trigger a failure.
        ShrinkResult result = JsonShrinker.create().shrink(root, candidate -> {
            JsonNode node = MAPPER.readTree(candidate);
            JsonNode arr = node.path("orders");
            if (!arr.isArray()) {
                return false;
            }
            Set<String> seen = new HashSet<>();
            for (JsonNode el : arr) {
                JsonNode idNode = el.path("id");
                if (idNode.isTextual() && !idNode.asText().isEmpty()) {
                    if (!seen.add(idNode.asText())) {
                        return true;
                    }
                }
            }
            return false;
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        JsonNode minimizedOrders = result.getMinimizedNode().path("orders");
        assertTrue(minimizedOrders.isArray());
        assertEquals(2, minimizedOrders.size());
        // Both surviving objects should only have the "id" field left, minimized to the same non-empty string.
        assertEquals(1, minimizedOrders.get(0).size());
        assertEquals(1, minimizedOrders.get(1).size());
        assertEquals(minimizedOrders.get(0).get("id").asText(), minimizedOrders.get(1).get("id").asText());
    }

    @Test
    void shrinksEmptyableArrayToEmpty() throws Exception {
        String input = "{\"tags\":[\"alpha\",\"beta\",\"gamma\",\"delta\"],\"flag\":true}";
        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return root.path("tags").isArray() && root.path("flag").asBoolean(false);
        });

        assertEquals("{\"tags\":[],\"flag\":true}", result.getMinimizedCompactJson());
    }
}
