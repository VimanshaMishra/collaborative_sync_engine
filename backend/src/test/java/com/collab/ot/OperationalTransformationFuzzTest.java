package com.collab.ot;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property-style fuzzing of the OT engine. Every generated pair of concurrent
 * operations must converge regardless of application order (TP1), and every
 * transformed operation must consume exactly the document length produced by
 * the operation it was transformed against.
 */
class OperationalTransformationFuzzTest {

    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz     \n";
    private final OperationalTransformation ot = new OperationalTransformation();

    @Test
    void textOperationsConvergeAcrossThousandRandomPairs() {
        Random random = new Random(42);
        for (int iteration = 0; iteration < 1000; iteration++) {
            RichTextDocument base = RichTextDocument.fromPlainText(randomText(random, random.nextInt(40)));
            Delta a = randomDelta(random, base.length(), false);
            Delta b = randomDelta(random, base.length(), false);
            String aClient = "client-" + random.nextInt(1000);
            String bClient = "client-" + random.nextInt(1000);

            TransformResult result = ot.transform(a, b, aClient, bClient, base.length());

            RichTextDocument aThenB = result.bPrime().apply(a.apply(base));
            RichTextDocument bThenA = result.aPrime().apply(b.apply(base));

            assertThat(aThenB)
                    .as("iteration %d: a=%s b=%s aPrime=%s bPrime=%s",
                            iteration, a, b, result.aPrime(), result.bPrime())
                    .isEqualTo(bThenA);
            assertThat(result.aPrime().baseLength()).isEqualTo(b.apply(base).length());
            assertThat(result.bPrime().baseLength()).isEqualTo(a.apply(base).length());
        }
    }

    @Test
    void formattedOperationsConvergeAcrossFiveHundredRandomPairs() {
        Random random = new Random(7);
        for (int iteration = 0; iteration < 500; iteration++) {
            RichTextDocument base = RichTextDocument.fromPlainText(randomText(random, random.nextInt(30)));
            Delta a = randomDelta(random, base.length(), true);
            Delta b = randomDelta(random, base.length(), true);

            TransformResult result = ot.transform(a, b, "alice", "bob");
            RichTextDocument aThenB = result.bPrime().apply(a.apply(base));
            RichTextDocument bThenA = result.aPrime().apply(b.apply(base));

            assertThat(aThenB)
                    .as("iteration %d: a=%s b=%s", iteration, a, b)
                    .isEqualTo(bThenA);
        }
    }

    @Test
    void serverCanApplyLongChainOfStaleConcurrentOperations() {
        Random random = new Random(99);
        List<RichTextDocument> states = new ArrayList<>();
        List<Delta> accepted = new ArrayList<>();
        RichTextDocument current = RichTextDocument.fromPlainText(randomText(random, 50));
        states.add(current);

        for (int i = 0; i < 200; i++) {
            int baseVersion = random.nextInt(states.size());
            RichTextDocument base = states.get(baseVersion);
            Delta original = randomDelta(random, base.length(), i % 3 == 0);

            Delta transformed = original;
            for (int version = baseVersion; version < accepted.size(); version++) {
                // Both the incoming operation and accepted[version] were
                // created against the document state at this version.
                int baseDocumentLength = states.get(version).length();
                transformed = ot.transform(transformed, accepted.get(version),
                        "client-" + i, "client-" + version, baseDocumentLength).aPrime();
            }

            assertThat(transformed.baseLength()).isEqualTo(current.length());
            current = transformed.apply(current);
            accepted.add(transformed);
            states.add(current);
        }

        assertThat(current.length()).isGreaterThanOrEqualTo(0);
        assertThat(accepted).hasSize(200);
    }

    private Delta randomDelta(Random random, int baseLength, boolean withFormatting) {
        List<Op> ops = new ArrayList<>();
        int consumed = 0;
        while (consumed < baseLength) {
            int remaining = baseLength - consumed;
            int choice = random.nextInt(6);
            if (choice <= 1) {
                int length = 1 + random.nextInt(Math.min(5, remaining));
                ops.add(Op.delete(length));
                consumed += length;
            } else if (choice == 2) {
                ops.add(randomInsert(random, withFormatting));
            } else {
                int length = 1 + random.nextInt(Math.min(6, remaining));
                ops.add(randomRetain(random, length, withFormatting));
                consumed += length;
            }
        }
        if (random.nextInt(3) == 0) {
            ops.add(randomInsert(random, withFormatting));
        }
        return Delta.of(ops);
    }

    private Op randomInsert(Random random, boolean withFormatting) {
        String text = randomText(random, 1 + random.nextInt(5));
        if (!withFormatting) {
            return Op.insert(text);
        }
        Map<String, Object> attributes = new LinkedHashMap<>();
        if (random.nextBoolean()) {
            attributes.put("bold", random.nextBoolean());
        }
        if (random.nextInt(4) == 0) {
            attributes.put("color", random.nextBoolean() ? "red" : "blue");
        }
        return attributes.isEmpty() ? Op.insert(text) : Op.insert(text, attributes);
    }

    private Op randomRetain(Random random, int length, boolean withFormatting) {
        if (!withFormatting || random.nextInt(3) != 0) {
            return Op.retain(length);
        }
        Map<String, Object> attributes = new LinkedHashMap<>();
        if (random.nextBoolean()) {
            attributes.put("bold", random.nextBoolean());
        }
        if (random.nextBoolean()) {
            attributes.put("italic", random.nextBoolean());
        }
        return attributes.isEmpty() ? Op.retain(length) : Op.retain(length, attributes);
    }

    private String randomText(Random random, int length) {
        StringBuilder builder = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            builder.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }
}
