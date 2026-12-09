package com.collab.ot;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * An immutable, normalized operational-transformation delta.
 *
 * <p>The wire format is the Quill Delta array format:</p>
 * <pre>{@code
 * [{"retain": 4}, {"insert": "Hello", "attributes": {"bold": true}}, {"delete": 2}]
 * }</pre>
 *
 * <p>Adjacent operations of the same kind (and equal attributes) are merged.
 * A delta must be applied to a document whose length equals {@link #baseLength()}.
 * The resulting document length is {@link #targetLength()}.</p>
 */
@JsonSerialize(using = DeltaJsonSerializer.class)
@JsonDeserialize(using = DeltaJsonDeserializer.class)
public final class Delta {

    private static final Delta EMPTY = new Delta(List.of());

    private final List<Op> ops;
    private final int baseLength;
    private final int targetLength;

    private Delta(List<Op> ops) {
        this.ops = normalize(ops);
        int base = 0;
        int target = 0;
        for (Op op : this.ops) {
            base += op.baseLength();
            target += op.targetLength();
        }
        this.baseLength = base;
        this.targetLength = target;
    }

    public static Delta of(Op... ops) {
        return new Delta(List.of(ops));
    }

    public static Delta of(List<Op> ops) {
        return ops.isEmpty() ? EMPTY : new Delta(ops);
    }

    public static Delta empty() {
        return EMPTY;
    }

    public static Delta insert(String text) {
        return new Delta(List.of(Op.insert(text)));
    }

    public static Delta insert(String text, java.util.Map<String, Object> attributes) {
        return new Delta(List.of(Op.insert(text, attributes)));
    }

    public static Delta retain(int length) {
        return new Delta(List.of(Op.retain(length)));
    }

    public static Delta delete(int length) {
        return new Delta(List.of(Op.delete(length)));
    }

    /**
     * Convenience factory for the "replace" operation required by the domain
     * model. Internally it is a retain + delete + insert, which keeps the OT
     * engine minimal while still supporting replacement semantics.
     */
    public static Delta replace(int position, int length, String text) {
        if (position < 0) {
            throw new OtValidationException("Replace position must be non-negative");
        }
        if (length < 0) {
            throw new OtValidationException("Replace length must be non-negative");
        }
        List<Op> ops = new ArrayList<>();
        if (position > 0) {
            ops.add(Op.retain(position));
        }
        if (length > 0) {
            ops.add(Op.delete(length));
        }
        if (!text.isEmpty()) {
            ops.add(Op.insert(text));
        }
        return of(ops);
    }

    public List<Op> ops() {
        return ops;
    }

    public int baseLength() {
        return baseLength;
    }

    public int targetLength() {
        return targetLength;
    }

    public boolean isEmpty() {
        return ops.isEmpty();
    }

    /** True when the delta only moves a cursor and changes no content. */
    public boolean isNoOp() {
        return ops.stream().allMatch(op -> op.isRetain() && !op.hasAttributes());
    }

    /** A document delta contains inserts only. */
    public boolean isDocumentDelta() {
        return ops.stream().allMatch(Op::isInsert);
    }

    /**
     * Returns an equivalent delta that explicitly consumes {@code documentLength}
     * characters by appending a trailing retain when needed. Transform uses this
     * to align two partial concurrent operations on the same base document.
     */
    public Delta padTo(int documentLength) {
        if (baseLength > documentLength) {
            throw new OtValidationException(
                    "Operation base length " + baseLength + " exceeds document length " + documentLength);
        }
        if (baseLength == documentLength) {
            return this;
        }
        List<Op> padded = new ArrayList<>(ops);
        padded.add(Op.retain(documentLength - baseLength));
        return Delta.of(padded);
    }

    /**
     * Applies this delta to a rich-text document. The document is immutable;
     * a new instance is returned.
     */
    public RichTextDocument apply(RichTextDocument document) {
        Objects.requireNonNull(document, "document");
        if (baseLength > document.length()) {
            throw new OtValidationException(
                    "Operation base length " + baseLength + " exceeds document length " + document.length());
        }
        // Quill deltas may omit trailing retains; the untouched suffix of the
        // document is preserved implicitly. This is what makes partial client
        // operations such as [retain 5, insert "x"] valid against a longer doc.
        RichTextDocument result = document;
        int position = 0;
        for (Op op : ops) {
            switch (op.type()) {
                case INSERT -> {
                    result = result.insert(position, op.text(), op.attributes());
                    position += op.length();
                }
                case RETAIN -> {
                    if (op.hasAttributes()) {
                        result = result.format(position, op.length(), op.attributes());
                    }
                    position += op.length();
                }
                case DELETE -> result = result.delete(position, op.length());
            }
        }
        return result;
    }

    /** Applies this delta to a plain string. Intended for tests and previews. */
    public String apply(String plainText) {
        return apply(RichTextDocument.fromPlainText(plainText)).toPlainText();
    }

    private static List<Op> normalize(List<Op> input) {
        Objects.requireNonNull(input, "ops");
        List<Op> result = new ArrayList<>(input.size());
        for (Op op : input) {
            Objects.requireNonNull(op, "op");
            if (!result.isEmpty()) {
                Op last = result.getLast();
                if (last.type() == op.type() && last.attributes().equals(op.attributes())) {
                    switch (op.type()) {
                        case INSERT -> {
                            result.set(result.size() - 1,
                                    Op.insert(last.text() + op.text(), last.attributes()));
                            continue;
                        }
                        case RETAIN -> {
                            result.set(result.size() - 1,
                                    Op.retain(last.length() + op.length(), last.attributes()));
                            continue;
                        }
                        case DELETE -> {
                            result.set(result.size() - 1, Op.delete(last.length() + op.length()));
                            continue;
                        }
                    }
                }
            }
            result.add(op);
        }
        return Collections.unmodifiableList(result);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Delta delta && ops.equals(delta.ops);
    }

    @Override
    public int hashCode() {
        return ops.hashCode();
    }

    @Override
    public String toString() {
        return "Delta" + ops;
    }
}
