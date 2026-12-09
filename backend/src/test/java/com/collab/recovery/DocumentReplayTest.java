package com.collab.recovery;

import com.collab.ot.Delta;
import com.collab.ot.Op;
import com.collab.ot.RichTextDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentReplayTest {

    private final RichTextDocument base = RichTextDocument.fromPlainText("abc");

    @Test
    void replaysContiguousEvents() {
        DocumentReplay.Result result = DocumentReplay.replay(base, 5, List.of(
                new DocumentReplay.Event(6, Delta.of(Op.retain(3), Op.insert("X"))),
                new DocumentReplay.Event(7, Delta.of(Op.delete(1)))
        ), 7);

        assertThat(result.content().toPlainText()).isEqualTo("bcX");
        assertThat(result.version()).isEqualTo(7);
        assertThat(result.applied()).isEqualTo(2);
    }

    @Test
    void ignoresDuplicateEventVersions() {
        DocumentReplay.Result result = DocumentReplay.replay(base, 5, List.of(
                new DocumentReplay.Event(6, Delta.of(Op.retain(3), Op.insert("X"))),
                new DocumentReplay.Event(6, Delta.of(Op.retain(3), Op.insert("X")))
        ), 6);

        assertThat(result.content().toPlainText()).isEqualTo("abcX");
        assertThat(result.applied()).isEqualTo(1);
    }

    @Test
    void rejectsVersionGaps() {
        assertThatThrownBy(() -> DocumentReplay.replay(base, 5, List.of(
                new DocumentReplay.Event(6, Delta.of(Op.retain(3), Op.insert("X"))),
                new DocumentReplay.Event(8, Delta.of(Op.retain(4), Op.insert("Y")))
        ), 8)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Missing event version 7");
    }

    @Test
    void rejectsIncompleteReplay() {
        assertThatThrownBy(() -> DocumentReplay.replay(base, 5, List.of(
                new DocumentReplay.Event(6, Delta.of(Op.retain(3), Op.insert("X")))
        ), 7)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("target was 7");
    }

    @Test
    void returnsBaseWhenTargetEqualsBaseVersion() {
        DocumentReplay.Result result = DocumentReplay.replay(base, 5, List.of(), 5);
        assertThat(result.content()).isEqualTo(base);
        assertThat(result.applied()).isZero();
    }
}
