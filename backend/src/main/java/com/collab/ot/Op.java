package com.collab.ot;

import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * A single immutable component of a {@link Delta}.
 *
 * <p>An insert carries the inserted text and optional inline attributes
 * (for example {@code bold=true}). A retain or delete carries only a length.
 * A retain may also carry attributes, which means "format this range" in the
 * Quill Delta protocol. A {@code null} attribute value removes that attribute.</p>
 */
@JsonSerialize(using = OpJsonSerializer.class)
@JsonDeserialize(using = OpJsonDeserializer.class)
public record Op(OpType type, int length, String text, Map<String, Object> attributes) {

    public Op {
        Objects.requireNonNull(type, "type");
        if (length <= 0) {
            throw new OtValidationException("Operation length must be positive, got " + length);
        }
        switch (type) {
            case INSERT -> {
                if (text == null || text.isEmpty()) {
                    throw new OtValidationException("Insert text must not be empty");
                }
                if (text.length() != length) {
                    throw new OtValidationException("Insert length does not match text length");
                }
            }
            case RETAIN, DELETE -> {
                if (text != null) {
                    throw new OtValidationException(type + " must not carry text");
                }
                if (type == OpType.DELETE && attributes != null && !attributes.isEmpty()) {
                    throw new OtValidationException("Delete must not carry attributes");
                }
            }
        }
        attributes = immutableAttributes(attributes);
    }

    public static Op insert(String text) {
        return insert(text, null);
    }

    public static Op insert(String text, Map<String, Object> attributes) {
        Objects.requireNonNull(text, "text");
        return new Op(OpType.INSERT, text.length(), text, attributes);
    }

    public static Op retain(int length) {
        return new Op(OpType.RETAIN, length, null, null);
    }

    public static Op retain(int length, Map<String, Object> attributes) {
        return new Op(OpType.RETAIN, length, null, attributes);
    }

    public static Op delete(int length) {
        return new Op(OpType.DELETE, length, null, null);
    }

    public boolean isInsert() {
        return type == OpType.INSERT;
    }

    public boolean isRetain() {
        return type == OpType.RETAIN;
    }

    public boolean isDelete() {
        return type == OpType.DELETE;
    }

    public boolean hasAttributes() {
        return !attributes.isEmpty();
    }

    /** Number of characters of the input document consumed by this operation. */
    public int baseLength() {
        return isInsert() ? 0 : length;
    }

    /** Number of characters contributed to the output document by this operation. */
    public int targetLength() {
        return isDelete() ? 0 : length;
    }

    public Op withLength(int newLength) {
        if (newLength == length) {
            return this;
        }
        return switch (type) {
            case INSERT -> throw new OtValidationException("Cannot resize an insert");
            case RETAIN -> retain(newLength, attributes);
            case DELETE -> delete(newLength);
        };
    }

    static Map<String, Object> immutableAttributes(Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return Map.of();
        }
        // LinkedHashMap + unmodifiableMap rather than Map.copyOf because Quill
        // uses null attribute values to remove formatting.
        return Collections.unmodifiableMap(new LinkedHashMap<>(attributes));
    }
}
