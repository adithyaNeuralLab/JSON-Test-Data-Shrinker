package io.github.adithyaneurallab.jsonshrinker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NestedJsonShrinkingTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void shrinksDeeplyNestedObjectToMinimalReproducer() throws Exception {
        String input = """
                {
                  "requestId": "req-99887766",
                  "timestamp": "2026-12-25T10:15:30Z",
                  "metadata": {
                    "region": "us-east-1",
                    "retries": 4,
                    "headers": {
                      "x-trace-id": "abcdef123456",
                      "x-env": "staging"
                    }
                  },
                  "account": {
                    "id": "acc-42",
                    "owner": "Jane Doe",
                    "tier": "enterprise",
                    "billing": {
                      "currency": "USD",
                      "balanceCents": -125000,
                      "autoRenew": true,
                      "notes": "Long unused billing notes that do not affect the bug"
                    }
                  },
                  "auditTrail": [
                    {"actor": "system", "action": "created"},
                    {"actor": "user", "action": "updated"}
                  ]
                }
                """;

        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            JsonNode balance = root.path("account").path("billing").path("balanceCents");
            return balance.isNumber() && balance.longValue() < 0;
        });

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertTrue(result.isReachedLocalMinimum());
        assertEquals("{\"account\":{\"billing\":{\"balanceCents\":-1}}}", result.getMinimizedCompactJson());
        assertTrue(result.getFinalCompactSize() < result.getOriginalCompactSize());
        assertTrue(result.getFinalNodeCount() < result.getOriginalNodeCount());
        assertTrue(result.getCompactSizeReductionPercent() > 80.0);
    }

    @Test
    void hoistsAndUnwrapsNestedContainersWhenSchemaAllows() {
        String input = """
                {
                  "outer": {
                    "middle": [
                      {
                        "inner": "trigger-value"
                      }
                    ]
                  }
                }
                """;

        // Failure triggers whenever the serialized JSON contains the substring "trigger".
        ShrinkResult result = JsonShrinker.create().shrink(input, candidate -> candidate.contains("trigger"));

        assertEquals(StopReason.LOCAL_MINIMUM, result.getStopReason());
        assertEquals("\"trigger\"", result.getMinimizedCompactJson());
        assertEquals(1, result.getFinalNodeCount());
    }

    @Test
    void shrinksFromFileAndSupportsPrettyPrint(@TempDir Path tempDir) throws Exception {
        Path file = tempDir.resolve("failing-payload.json");
        String input = """
                {
                  "unused1": "aaaaaaaaaaaaaaaaaaaaaaaaa",
                  "unused2": [1, 2, 3, 4, 5],
                  "config": {
                    "mode": "broken",
                    "extra": true
                  }
                }
                """;
        Files.writeString(file, input, StandardCharsets.UTF_8);

        ShrinkConfig config = ShrinkConfig.builder()
                .prettyPrintResult(true)
                .build();

        ShrinkResult result = JsonShrinker.shrink(file, candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return "broken".equals(root.path("config").path("mode").asText());
        }, config);

        assertEquals("{\"config\":{\"mode\":\"broken\"}}", result.getMinimizedCompactJson());
        assertTrue(result.getMinimizedJson().contains("\n"));
        assertEquals(MAPPER.readTree(result.getMinimizedCompactJson()), result.getMinimizedNode());

        // Also verify java.io.File overload
        ShrinkResult fileResult = JsonShrinker.create().shrink(file.toFile(), candidate -> {
            JsonNode root = MAPPER.readTree(candidate);
            return "broken".equals(root.path("config").path("mode").asText());
        });
        assertEquals("{\"config\":{\"mode\":\"broken\"}}", fileResult.getMinimizedCompactJson());
    }

    @Test
    void shrinksFromParsedJsonNode() throws Exception {
        JsonNode root = MAPPER.readTree("{\"a\":1,\"b\":2,\"c\":{\"d\":500,\"e\":\"noise\"}}");
        ShrinkResult result = JsonShrinker.create().shrink(root, candidate -> {
            JsonNode n = MAPPER.readTree(candidate);
            return n.path("c").path("d").asInt(0) >= 100;
        });

        assertEquals("{\"c\":{\"d\":100}}", result.getMinimizedCompactJson());
    }
}
