# JSON Test Data Shrinker

[![Maven Central](https://img.shields.io/maven-central/v/io.github.adithyaneurallab/json-test-data-shrinker.svg)](https://central.sonatype.com/artifact/io.github.adithyaneurallab/json-test-data-shrinker)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

A deterministic, structure-aware Java 17+ library (distributed on [Maven Central](https://central.sonatype.com/artifact/io.github.adithyaneurallab/json-test-data-shrinker)) that takes a large failing JSON input and a user-supplied failure predicate, then produces the smallest valid JSON input it can find that still reproduces the same bug.

Built on **Jackson's tree model** (`JsonNode`) with **delta debugging (`ddmin`)**, the core library has **no compile-time dependency on any test framework** (JUnit 5 is test-scoped only).

---

## Features

- **Structure-Aware Shrinking**:
  - Recursively removes object fields using delta debugging (`ddmin`)
  - Deletes array chunks and individual elements using delta debugging (`ddmin`)
  - Simplifies nested objects and arrays (emptying to `{}` / `[]`, replacing with `null`, and hoisting/unwrapping nested values)
  - Shortens strings with `ddmin` over Unicode code points and simplifies remaining characters
  - Reduces integers toward `0` via binary search and simplifies floating-point/decimal scale and magnitude
  - Simplifies booleans when allowed
- **Delta Debugging First**: Tests large removals first (all removable fields/elements, half chunks, complements) before refining to smaller edits.
- **Configurable Failure Matching**: Distinguishes the target failure from unrelated exceptions, per-evaluation timeouts, constraint violations, and passing runs.
- **Protected Paths & Constraints**: Preserves required JSON paths (`$.schemaVersion`, `$.user.id`, `$['meta.source']`, `$.items[0]`, `$.items[*].id`) and user-defined `JsonNode` / JSON string invariants.
- **Deterministic & Cached**: Deterministic traversal order and bounded canonical-JSON candidate caching avoid re-evaluating identical candidates.
- **Budgets & Progress Callbacks**: Configurable evaluation budget, overall time budget, per-evaluation timeout, and optional `ShrinkProgressListener`.
- **Transparent Reporting**: Returns minimized JSON, original/final byte sizes and node counts, evaluation and cache-hit counts, elapsed time, and `StopReason` (`LOCAL_MINIMUM`, `EVALUATION_BUDGET_EXHAUSTED`, or `TIME_BUDGET_EXHAUSTED`).

> **Note on Minimality:** When shrinking terminates with `StopReason.LOCAL_MINIMUM`, it means a full pass over all enabled strategies found no strictly smaller reproducing candidate. This is a **local minimum** with respect to the configured strategies and is **not** claimed to be a mathematically proven globally smallest JSON input.

---

## Requirements

- **Java 17** or later
- **Maven 3.8+** (for building from source)
- Runtime dependency: `com.fasterxml.jackson.core:jackson-databind` (`2.18.2`)

---

## Maven Dependency & Installation

### Add as a Maven Dependency

```xml
<dependency>
    <groupId>io.github.adithyaneurallab</groupId>
    <artifactId>json-test-data-shrinker</artifactId>
    <version>1.0.0</version>
</dependency>
```

### Build, Test, and Install Locally

Clone the repository and use standard Maven commands:

```bash
git clone https://github.com/adithyaNeuralLab/JSON-Test-Data-Shrinker.git
cd JSON-Test-Data-Shrinker

# Compile and run the JUnit 5 test suite
mvn clean test

# Package the library JAR (and sources JAR) into target/
mvn package

# Install into your local Maven repository (~/.m2/repository)
mvn clean install
```

The packaged artifacts are produced at:
- `target/json-test-data-shrinker-1.0.0.jar`
- `target/json-test-data-shrinker-1.0.0-sources.jar`
- `target/json-test-data-shrinker-1.0.0-javadoc.jar`

### Publishing to Maven Central (Sonatype Central Portal)

`pom.xml` includes a `release` profile configured with `maven-source-plugin`, `maven-javadoc-plugin`, `maven-gpg-plugin`, and `central-publishing-maven-plugin`:

1. Verify the `io.github.adithyaneurallab` namespace on [Sonatype Central Portal](https://central.sonatype.com) (sign in with GitHub) and generate a **User Token**.
2. Create a GPG signing key and publish its public key to a keyserver (e.g., `keyserver.ubuntu.com`).
3. Configure `~/.m2/settings.xml` with `<server><id>central</id>...</server>` and run:

```bash
mvn -Prelease clean deploy
```

Alternatively, add the repository secrets `MAVEN_CENTRAL_USERNAME`, `MAVEN_CENTRAL_PASSWORD`, `GPG_PRIVATE_KEY`, and `GPG_PASSPHRASE` in GitHub and publish via the **Publish to Maven Central** GitHub Actions workflow.

---

## Runnable Example: Wrapping a Failing Test

The example below wraps a failing checkout validator without coupling to any test framework, configures a `FailureMatcher` so unrelated `NullPointerException`s are rejected, protects `$.currency`, sets budgets, and logs progress updates:

```java
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.adithyaneurallab.jsonshrinker.FailureMatcher;
import io.github.adithyaneurallab.jsonshrinker.JsonShrinker;
import io.github.adithyaneurallab.jsonshrinker.ShrinkConfig;
import io.github.adithyaneurallab.jsonshrinker.ShrinkResult;
import io.github.adithyaneurallab.jsonshrinker.ThrowingJsonConsumer;

import java.time.Duration;

public class ShrinkCheckoutBugExample {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    public static void main(String[] args) {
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

        // Wrap the failing code under test
        ThrowingJsonConsumer checkoutValidator = candidateJson -> {
            JsonNode order = MAPPER.readTree(candidateJson);
            if (!order.has("currency")) {
                // Unrelated exception: rejected by FailureMatcher
                throw new NullPointerException("currency is required");
            }
            double total = 0.0;
            for (JsonNode item : order.path("items")) {
                total += item.path("qty").asInt(1) * item.path("unitPrice").asDouble(0.0);
            }
            if (total < 0.0) {
                // Target bug we want to reproduce with minimal JSON
                throw new IllegalStateException("Order total became negative: " + total);
            }
        };

        ShrinkConfig config = ShrinkConfig.builder()
                .failureMatcher(FailureMatcher.exceptionTypeAndMessageContains(
                        IllegalStateException.class, "Order total became negative"))
                .protectPath("$.currency")
                .maxEvaluations(1_000)
                .timeout(Duration.ofSeconds(10))
                .evaluationTimeout(Duration.ofMillis(500))
                .prettyPrintResult(true)
                .progressListener(p -> System.out.printf(
                        "[%s] %dB -> %dB (evals=%d, cacheHits=%d)%n",
                        p.phase(), p.originalSize(), p.currentSize(), p.evaluations(), p.cacheHits()))
                .build();

        ShrinkResult result = JsonShrinker.shrinkOnFailure(failingOrderJson, checkoutValidator, config);

        System.out.println("Stop reason: " + result.getStopReason());
        System.out.println("Original compact size: " + result.getOriginalCompactSize() + " bytes");
        System.out.println("Final compact size:    " + result.getFinalCompactSize() + " bytes");
        System.out.println("Evaluations:           " + result.getEvaluations());
        System.out.println("Elapsed:               " + result.getElapsedTime().toMillis() + " ms");
        System.out.println("Minimized JSON:\n" + result.getMinimizedJson());
    }
}
```

### Using a Boolean Predicate or File Input

```java
// From a JSON string with a boolean predicate
ShrinkResult result = JsonShrinker.create()
        .shrink(jsonString, candidate -> reproducesBug(candidate));

// From a java.nio.file.Path or java.io.File
ShrinkResult fileResult = JsonShrinker.shrink(
        Path.of("failing-payload.json"),
        candidate -> reproducesBug(candidate),
        ShrinkConfig.builder().prettyPrintResult(true).build()
);
```

---

## Before-and-After JSON Example

### Before (580 compact bytes, 39 JSON nodes)

```json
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
```

### After (47 compact bytes, 5 JSON nodes — >91% reduction, `StopReason.LOCAL_MINIMUM`)

```json
{
  "currency" : "USD",
  "items" : [ {
    "unitPrice" : -1
  } ]
}
```

---

## Configuration Reference

Configure shrinking via `ShrinkConfig.builder()`:

| Option | Default | Description |
| --- | --- | --- |
| `maxEvaluations(int)` | `10_000` | Maximum number of predicate/test evaluations (excluding cache hits). |
| `timeout(Duration)` | `30s` | Overall wall-clock time budget (`null` disables the time limit). |
| `evaluationTimeout(Duration)` | `null` | Per-evaluation timeout; slower candidates are classified as `TIMED_OUT`. |
| `failureMatcher(FailureMatcher)` | `null` | Distinguishes target exceptions from unrelated failures. For `shrinkOnFailure`, defaults to matching the initial exception class. |
| `protectPath(String)` | none | JSONPath expression preserved untouched (`$.a.b`, `$['a.b']`, `$.items[0]`, `$.items[*]`, `$.items[*].id`). |
| `constraint(Predicate<JsonNode>)` | none | Structural invariant every candidate must satisfy before evaluation. |
| `jsonConstraint(Predicate<String>)` | none | Raw JSON string invariant every candidate must satisfy before evaluation. |
| `cachingEnabled(boolean)` | `true` | Caches canonical JSON candidates to avoid duplicate evaluations. |
| `maxCacheSize(int)` | `100_000` | Maximum entries retained in the bounded LRU evaluation cache. |
| `prettyPrintResult(boolean)` | `false` | Formats `ShrinkResult#getMinimizedJson()` with indentation when `true`. |
| `shrinkObjects(boolean)` | `true` | Enable/disable `ddmin` object field removal. |
| `shrinkArrays(boolean)` | `true` | Enable/disable `ddmin` array chunk and element deletion. |
| `simplifyStructures(boolean)` | `true` | Enable/disable emptying containers, replacing with `null`, and unwrapping nested values. |
| `shrinkStrings(boolean)` | `true` | Enable/disable string `ddmin` shortening and ASCII character simplification. |
| `shrinkNumbers(boolean)` | `true` | Enable/disable integer binary search and decimal reduction toward `0`. |
| `shrinkBooleans(boolean)` | `true` | Enable/disable boolean simplification. |
| `progressListener(ShrinkProgressListener)` | `null` | Callback notified on start, each accepted improvement, and completion. |
| `objectMapper(ObjectMapper)` | default | Custom Jackson `ObjectMapper` (defensively copied). |

### Error Handling

- **`InvalidJsonException`**: Thrown with line and column numbers (and file path when reading from disk) if the input is blank, syntactically invalid, or has trailing garbage tokens.
- **`InitialInputDoesNotFailException`**: Thrown before shrinking begins if the initial input passes (`PASSED`), throws a non-matching exception (`UNRELATED_FAILURE`, original throwable attached as cause), exceeds `evaluationTimeout` (`TIMED_OUT`), or violates a user constraint (`CONSTRAINT_VIOLATED`).
- **`JsonShrinkException`**: Base unchecked exception (also thrown for file I/O errors).

---

## Project Structure

```text
.
├── pom.xml
├── LICENSE
├── README.md
└── src
    ├── main/java/io/github/adithyaneurallab/jsonshrinker/
    │   ├── JsonShrinker.java                 # Public entry point
    │   ├── ShrinkConfig.java                 # Immutable builder-based configuration
    │   ├── ShrinkResult.java                 # Minimized JSON, size/eval metrics, StopReason
    │   ├── StopReason.java                   # LOCAL_MINIMUM, EVALUATION_BUDGET_EXHAUSTED, TIME_BUDGET_EXHAUSTED
    │   ├── EvaluationOutcome.java            # REPRODUCED, PASSED, UNRELATED_FAILURE, TIMED_OUT, CONSTRAINT_VIOLATED
    │   ├── FailurePredicate.java             # Boolean failure predicate
    │   ├── ThrowingJsonConsumer.java         # Throwing test wrapper
    │   ├── FailureMatcher.java               # Exception type/message/root-cause/stack matchers
    │   ├── ShrinkProgress.java               # Immutable progress snapshot record
    │   ├── ShrinkProgressListener.java       # Progress callback interface
    │   ├── JsonShrinkException.java          # Base exception
    │   ├── InvalidJsonException.java         # Syntax error with line/column info
    │   ├── InitialInputDoesNotFailException.java
    │   └── internal/
    │       ├── ShrinkEngine.java             # Fixed-point shrinking loop & strict JSON parsing
    │       ├── CandidateEvaluator.java       # Caching, budgets, timeouts, constraints, progress
    │       ├── DeltaDebugger.java            # Reusable deterministic ddmin implementation
    │       ├── PathProtector.java            # JSONPath parser & ancestor/index/wildcard protection
    │       ├── JsonPath.java                 # Concrete tree path representation
    │       ├── JsonSizeMetric.java           # Strict total ordering (UTF-8 bytes, node count, lex)
    │       ├── JsonTreeNavigation.java       # Immutable-safe tree lookup and replacement
    │       ├── ShrinkStrategy.java           # Strategy SPI
    │       └── strategy/
    │           ├── ObjectFieldShrinkStrategy.java
    │           ├── ArrayElementShrinkStrategy.java
    │           ├── StructureSimplificationStrategy.java
    │           ├── StringShrinkStrategy.java
    │           ├── NumberShrinkStrategy.java
    │           └── BooleanShrinkStrategy.java
    └── test/java/io/github/adithyaneurallab/jsonshrinker/
        ├── NestedJsonShrinkingTest.java
        ├── ArrayShrinkingTest.java
        ├── PrimitiveShrinkingTest.java
        ├── ProtectedPathsAndConstraintsTest.java
        ├── FailureMatchingAndErrorsTest.java
        └── BudgetCachingAndDeterminismTest.java
```

---

## License

This project is licensed under the [MIT License](LICENSE).
