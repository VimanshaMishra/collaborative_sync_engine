package com.collab.ot;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class OperationalTransformationTest {

    private final OperationalTransformation ot = new OperationalTransformation();

    @Test
    void concurrentInsertsAtDifferentPositionsConverge() {
        RichTextDocument base = RichTextDocument.fromPlainText("Hello world");

        Delta a = Delta.of(Op.retain(5), Op.insert(" brave"));
        Delta b = Delta.of(Op.retain(11), Op.insert("!"));

        TransformResult result = ot.transform(a, b, "client-a", "client-b");
        RichTextDocument aThenB = result.bPrime().apply(a.apply(base));
        RichTextDocument bThenA = result.aPrime().apply(b.apply(base));

        assertThat(aThenB).isEqualTo(bThenA);
        assertThat(aThenB.toPlainText()).isEqualTo("Hello brave world!");
    }

    @Test
    void concurrentInsertsAtSamePositionUseDeterministicClientOrder() {
        RichTextDocument base = RichTextDocument.fromPlainText("ab");

        Delta a = Delta.of(Op.retain(1), Op.insert("A"));
        Delta b = Delta.of(Op.retain(1), Op.insert("B"));

        TransformResult ab = ot.transform(a, b, "a-client", "b-client");
        RichTextDocument abResult = ab.aPrime().apply(b.apply(base));
        RichTextDocument baResult = ab.bPrime().apply(a.apply(base));
        assertThat(abResult).isEqualTo(baResult);
        assertThat(abResult.toPlainText()).isEqualTo("aABb");

        // Reversing the client id argument order reverses the insert order,
        // but both clients still converge.
        TransformResult ba = ot.transform(b, a, "b-client", "a-client");
        assertThat(ba.aPrime().apply(a.apply(base))).isEqualTo(ba.bPrime().apply(b.apply(base)));
    }

    @Test
    void insertAndDeleteConverge() {
        RichTextDocument base = RichTextDocument.fromPlainText("abcdef");

        Delta insert = Delta.of(Op.retain(2), Op.insert("XY"));
        Delta delete = Delta.of(Op.retain(4), Op.delete(2));

        TransformResult result = ot.transform(insert, delete, "inserter", "deleter");
        RichTextDocument insertThenDelete = result.bPrime().apply(insert.apply(base));
        RichTextDocument deleteThenInsert = result.aPrime().apply(delete.apply(base));

        assertThat(insertThenDelete).isEqualTo(deleteThenInsert);
        assertThat(insertThenDelete.toPlainText()).isEqualTo("abXYcd");
    }

    @Test
    void overlappingDeletesConverge() {
        RichTextDocument base = RichTextDocument.fromPlainText("abcdefghij");

        Delta a = Delta.of(Op.retain(2), Op.delete(5));
        Delta b = Delta.of(Op.retain(4), Op.delete(5));

        TransformResult result = ot.transform(a, b, "a", "b");
        assertThat(result.bPrime().apply(a.apply(base)))
                .isEqualTo(result.aPrime().apply(b.apply(base)));
    }

    @Test
    void mixedInsertDeleteAndRetainConverge() {
        RichTextDocument base = RichTextDocument.fromPlainText("The quick brown fox jumps");

        Delta a = Delta.of(Op.retain(4), Op.insert("very "), Op.retain(6), Op.delete(3));
        Delta b = Delta.of(Op.retain(10), Op.delete(6), Op.insert("red"));

        TransformResult result = ot.transform(a, b, "alice", "bob");
        RichTextDocument aThenB = result.bPrime().apply(a.apply(base));
        RichTextDocument bThenA = result.aPrime().apply(b.apply(base));

        assertThat(aThenB).isEqualTo(bThenA);
    }

    @Test
    void concurrentFormattingMergesInsteadOfLosingAnAttribute() {
        RichTextDocument base = RichTextDocument.fromPlainText("hello");

        Delta bold = Delta.of(Op.retain(5, Map.of("bold", true)));
        Delta italic = Delta.of(Op.retain(5, Map.of("italic", true)));

        TransformResult result = ot.transform(bold, italic, "alice", "bob");
        RichTextDocument boldThenItalic = result.bPrime().apply(bold.apply(base));
        RichTextDocument italicThenBold = result.aPrime().apply(italic.apply(base));

        assertThat(boldThenItalic).isEqualTo(italicThenBold);
        assertThat(boldThenItalic.segments().getFirst().attributes())
                .containsEntry("bold", true)
                .containsEntry("italic", true);
    }

    @Test
    void conflictingFormattingValuesResolveDeterministically() {
        RichTextDocument base = RichTextDocument.fromPlainText("hello");

        Delta red = Delta.of(Op.retain(5, Map.of("color", "red")));
        Delta blue = Delta.of(Op.retain(5, Map.of("color", "blue")));

        TransformResult result = ot.transform(red, blue, "alice", "bob");
        RichTextDocument redThenBlue = result.bPrime().apply(red.apply(base));
        RichTextDocument blueThenRed = result.aPrime().apply(blue.apply(base));

        assertThat(redThenBlue).isEqualTo(blueThenRed);
        assertThat(redThenBlue.segments().getFirst().attributes()).containsEntry("color", "blue");
    }

    @Test
    void formattingAroundConcurrentInsertConverges() {
        RichTextDocument base = RichTextDocument.fromPlainText("hello world");

        Delta format = Delta.of(Op.retain(5, Map.of("bold", true)));
        Delta insert = Delta.of(Op.retain(5), Op.insert(" brave"));

        TransformResult result = ot.transform(format, insert, "formatter", "inserter");
        RichTextDocument formatThenInsert = result.bPrime().apply(format.apply(base));
        RichTextDocument insertThenFormat = result.aPrime().apply(insert.apply(base));

        assertThat(formatThenInsert).isEqualTo(insertThenFormat);
        // The inserted text must not accidentally become bold.
        assertThat(formatThenInsert.toPlainText()).isEqualTo("hello brave world");
        assertThat(formatThenInsert.segments().stream()
                .filter(segment -> segment.text().contains("brave"))
                .findFirst().orElseThrow().attributes()).doesNotContainKey("bold");
    }

    @Test
    void transformationPreservesBaseLengthInvariants() {
        RichTextDocument base = RichTextDocument.fromPlainText("0123456789");
        Delta a = Delta.of(Op.retain(2), Op.insert("abc"), Op.retain(3), Op.delete(2));
        Delta b = Delta.of(Op.retain(5), Op.delete(3), Op.insert("xyz"));

        TransformResult result = ot.transform(a, b, "a", "b", base.length());
        assertThat(result.aPrime().baseLength()).isEqualTo(b.apply(base).length());
        assertThat(result.bPrime().baseLength()).isEqualTo(a.apply(base).length());
    }

    @Test
    void laterWriterWinsEvenWithSmallerIdAndDoesNotReviveRemovedStyles() {
        Delta first = Delta.of(Op.retain(1, Map.of("bold", true, "color", "red")));
        Delta last = Delta.of(Op.retain(1, Map.of("color", "blue")));
        Delta clear = Delta.of(Op.retain(1, java.util.Collections.singletonMap("bold", null)));
        Delta rebased = ot.transform(first, last, "z", "a").bPrime();
        Delta finalEdit = ot.transform(clear, rebased, "y", "a").bPrime();
        var base = RichTextDocument.fromPlainText("x");
        var result = finalEdit.apply(clear.apply(first.apply(base)));
        assertThat(result.segments().getFirst().attributes()).containsOnlyKeys("color")
                .containsEntry("color", "blue");
    }
}
