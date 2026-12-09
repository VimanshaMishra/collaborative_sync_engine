package com.collab.ot;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeltaTest {

    @Test
    void appliesInsertRetainDeleteAndReplace() {
        RichTextDocument doc = RichTextDocument.fromPlainText("Hello world");

        Delta insert = Delta.of(Op.retain(5), Op.insert(" there"));
        assertThat(insert.apply(doc).toPlainText()).isEqualTo("Hello there world");

        Delta delete = Delta.of(Op.retain(6), Op.delete(5));
        assertThat(delete.apply(doc).toPlainText()).isEqualTo("Hello ");

        Delta replace = Delta.replace(6, 5, "OT");
        assertThat(replace.apply(doc).toPlainText()).isEqualTo("Hello OT");
    }

    @Test
    void appliesInlineFormattingAndRemoval() {
        RichTextDocument doc = RichTextDocument.fromPlainText("abcdef");

        Delta bold = Delta.of(Op.retain(4, Map.of("bold", true)), Op.retain(2));
        RichTextDocument bolded = bold.apply(doc);
        assertThat(bolded.segments()).hasSize(2);
        assertThat(bolded.segments().getFirst().attributes()).containsEntry("bold", true);

        Delta unbold = Delta.of(Op.retain(6, java.util.Collections.singletonMap("bold", null)));
        RichTextDocument plain = unbold.apply(bolded);
        assertThat(plain.toDelta()).isEqualTo(doc.toDelta());
    }

    @Test
    void rejectsOperationsThatDoNotMatchDocumentLength() {
        RichTextDocument doc = RichTextDocument.fromPlainText("abc");
        assertThatThrownBy(() -> Delta.of(Op.retain(5)).apply(doc))
                .isInstanceOf(OtValidationException.class)
                .hasMessageContaining("exceeds");
    }

    @Test
    void normalizesAdjacentOperations() {
        Delta delta = Delta.of(
                Op.insert("a"),
                Op.insert("b"),
                Op.retain(1),
                Op.retain(2),
                Op.delete(1),
                Op.delete(2));
        assertThat(delta.ops()).containsExactly(
                Op.insert("ab"), Op.retain(3), Op.delete(3));
    }

    @Test
    void documentRoundTripsThroughDelta() {
        RichTextDocument doc = RichTextDocument.fromPlainText("Hello")
                .format(0, 5, Map.of("bold", true))
                .insert(5, " world", Map.of("italic", true));
        assertThat(RichTextDocument.fromDelta(doc.toDelta())).isEqualTo(doc);
    }

    @Test
    void computesMinimalDiffBetweenDocuments() {
        RichTextDocument from = RichTextDocument.fromPlainText("The quick brown fox");
        RichTextDocument to = RichTextDocument.fromPlainText("The quick red fox");

        Delta diff = DeltaDiff.between(from, to);
        assertThat(diff.apply(from)).isEqualTo(to);
        assertThat(diff.baseLength()).isEqualTo(from.length());
    }

    @Test
    void replaceAllAlwaysProducesTarget() {
        RichTextDocument from = RichTextDocument.fromPlainText("old");
        RichTextDocument to = RichTextDocument.fromPlainText("brand new");
        assertThat(DeltaDiff.replaceAll(from, to).apply(from)).isEqualTo(to);
    }
}
