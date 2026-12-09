package com.collab.service;

import com.collab.ot.Delta;
import com.collab.ot.Op;
import com.collab.ot.OtValidationException;
import com.collab.ot.RichTextDocument;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentContentTest {

    @Test
    void normalizesNullToAnEmptyQuillDocument() {
        Delta normalized = DocumentContent.normalize(null);
        assertThat(RichTextDocument.fromDelta(normalized).toPlainText()).isEqualTo("\n");
    }

    @Test
    void appendsMissingTrailingNewline() {
        Delta normalized = DocumentContent.normalize(Delta.insert("hello"));
        assertThat(RichTextDocument.fromDelta(normalized).toPlainText()).isEqualTo("hello\n");
    }

    @Test
    void preservesExistingTrailingNewline() {
        Delta normalized = DocumentContent.normalize(Delta.insert("hello\n"));
        assertThat(RichTextDocument.fromDelta(normalized).toPlainText()).isEqualTo("hello\n");
    }

    @Test
    void rejectsChangeDeltasAsDocumentContent() {
        assertThatThrownBy(() -> DocumentContent.normalize(
                Delta.of(Op.retain(1), Op.insert("x"))))
                .isInstanceOf(OtValidationException.class);
    }
}
