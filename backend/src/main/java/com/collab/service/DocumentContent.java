package com.collab.service;

import com.collab.ot.Delta;
import com.collab.ot.Op;
import com.collab.ot.RichTextDocument;

import java.util.ArrayList;
import java.util.List;

/** Validation/normalization helpers for rich-text document deltas. */
public final class DocumentContent {

    private DocumentContent() {
    }

    /**
     * Quill expects a document to end with a newline. We enforce that invariant
     * so every client and the server agree on the final character.
     */
    public static Delta normalize(Delta content) {
        Delta delta = content == null ? Delta.empty() : content;
        if (!delta.isDocumentDelta()) {
            throw new com.collab.ot.OtValidationException("Document content may only contain insert operations");
        }
        RichTextDocument document = RichTextDocument.fromDelta(delta);
        if (document.isEmpty()) {
            return Delta.insert("\n");
        }
        if (!document.toPlainText().endsWith("\n")) {
            List<Op> ops = new ArrayList<>(delta.ops());
            ops.add(Op.insert("\n"));
            return Delta.of(ops);
        }
        return delta;
    }
}
