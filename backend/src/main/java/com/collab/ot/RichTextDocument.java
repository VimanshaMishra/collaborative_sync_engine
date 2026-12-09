package com.collab.ot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable rich-text document represented as a list of styled segments.
 * This is the authoritative in-memory representation used by the OT engine.
 * It is deliberately free of persistence and transport concerns.
 */
public final class RichTextDocument {

    public record Segment(String text, Map<String, Object> attributes) {
        public Segment {
            Objects.requireNonNull(text, "text");
            if (text.isEmpty()) {
                throw new OtValidationException("Segment text must not be empty");
            }
            attributes = Op.immutableAttributes(attributes);
        }
    }

    private static final RichTextDocument EMPTY = new RichTextDocument(List.of());

    private final List<Segment> segments;
    private final int length;

    private RichTextDocument(List<Segment> segments) {
        this.segments = List.copyOf(segments);
        this.length = this.segments.stream().mapToInt(segment -> segment.text().length()).sum();
    }

    public static RichTextDocument empty() {
        return EMPTY;
    }

    public static RichTextDocument fromPlainText(String text) {
        if (text == null || text.isEmpty()) {
            return EMPTY;
        }
        return new RichTextDocument(List.of(new Segment(text, Map.of())));
    }

    public static RichTextDocument fromDelta(Delta delta) {
        Objects.requireNonNull(delta, "delta");
        if (!delta.isDocumentDelta()) {
            throw new OtValidationException("A document delta may only contain inserts");
        }
        List<Segment> segments = new ArrayList<>();
        for (Op op : delta.ops()) {
            segments.add(new Segment(op.text(), op.attributes()));
        }
        return new RichTextDocument(segments);
    }

    public int length() {
        return length;
    }

    public boolean isEmpty() {
        return length == 0;
    }

    public List<Segment> segments() {
        return segments;
    }

    public String toPlainText() {
        StringBuilder builder = new StringBuilder(length);
        for (Segment segment : segments) {
            builder.append(segment.text());
        }
        return builder.toString();
    }

    /** Converts the document to an insert-only delta suitable for storage/transport. */
    public Delta toDelta() {
        List<Op> ops = new ArrayList<>(segments.size());
        for (Segment segment : segments) {
            ops.add(Op.insert(segment.text(), segment.attributes()));
        }
        return Delta.of(ops);
    }

    public RichTextDocument insert(int position, String text, Map<String, Object> attributes) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return this;
        }
        checkPosition(position);
        List<Segment> result = new ArrayList<>(segments.size() + 2);
        int cursor = 0;
        boolean inserted = false;
        for (Segment segment : segments) {
            int segEnd = cursor + segment.text().length();
            if (!inserted && position >= cursor && position <= segEnd) {
                if (position > cursor) {
                    result.add(new Segment(segment.text().substring(0, position - cursor), segment.attributes()));
                }
                result.add(new Segment(text, attributes));
                if (position < segEnd) {
                    result.add(new Segment(segment.text().substring(position - cursor), segment.attributes()));
                }
                inserted = true;
            } else {
                result.add(segment);
            }
            cursor = segEnd;
        }
        if (!inserted) {
            result.add(new Segment(text, attributes));
        }
        return new RichTextDocument(merge(result));
    }

    public RichTextDocument delete(int position, int deleteLength) {
        if (deleteLength == 0) {
            return this;
        }
        checkRange(position, deleteLength);
        List<Segment> result = new ArrayList<>();
        int cursor = 0;
        int deleteEnd = position + deleteLength;
        for (Segment segment : segments) {
            int segStart = cursor;
            int segEnd = cursor + segment.text().length();
            if (segEnd <= position || segStart >= deleteEnd) {
                result.add(segment);
            } else {
                if (segStart < position) {
                    result.add(new Segment(segment.text().substring(0, position - segStart), segment.attributes()));
                }
                if (segEnd > deleteEnd) {
                    result.add(new Segment(segment.text().substring(deleteEnd - segStart), segment.attributes()));
                }
            }
            cursor = segEnd;
        }
        return new RichTextDocument(merge(result));
    }

    /**
     * Applies inline attributes to a range. A {@code null} value removes the
     * attribute, matching Quill's formatting semantics.
     */
    public RichTextDocument format(int position, int formatLength, Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty() || formatLength == 0) {
            return this;
        }
        checkRange(position, formatLength);
        int formatEnd = position + formatLength;
        List<Segment> result = new ArrayList<>();
        int cursor = 0;
        for (Segment segment : segments) {
            int segStart = cursor;
            int segEnd = cursor + segment.text().length();
            if (segEnd <= position || segStart >= formatEnd) {
                result.add(segment);
            } else {
                int localStart = Math.max(position, segStart);
                int localEnd = Math.min(formatEnd, segEnd);
                if (segStart < localStart) {
                    result.add(new Segment(segment.text().substring(0, localStart - segStart), segment.attributes()));
                }
                String affected = segment.text().substring(localStart - segStart, localEnd - segStart);
                result.add(new Segment(affected, mergeAttributes(segment.attributes(), attributes)));
                if (localEnd < segEnd) {
                    result.add(new Segment(segment.text().substring(localEnd - segStart), segment.attributes()));
                }
            }
            cursor = segEnd;
        }
        return new RichTextDocument(merge(result));
    }

    private void checkPosition(int position) {
        if (position < 0 || position > length) {
            throw new OtValidationException("Position " + position + " out of bounds for length " + length);
        }
    }

    private void checkRange(int position, int rangeLength) {
        if (position < 0 || rangeLength < 0 || position + rangeLength > length) {
            throw new OtValidationException(
                    "Range [" + position + ", " + (position + rangeLength) + ") out of bounds for length " + length);
        }
    }

    private static Map<String, Object> mergeAttributes(Map<String, Object> base, Map<String, Object> changes) {
        Map<String, Object> merged = new LinkedHashMap<>(base);
        changes.forEach((key, value) -> {
            if (value == null) {
                merged.remove(key);
            } else {
                merged.put(key, value);
            }
        });
        return merged;
    }

    private static List<Segment> merge(List<Segment> input) {
        List<Segment> result = new ArrayList<>(input.size());
        for (Segment segment : input) {
            if (segment.text().isEmpty()) {
                continue;
            }
            if (!result.isEmpty()) {
                Segment last = result.getLast();
                if (last.attributes().equals(segment.attributes())) {
                    result.set(result.size() - 1,
                            new Segment(last.text() + segment.text(), last.attributes()));
                    continue;
                }
            }
            result.add(segment);
        }
        return result;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RichTextDocument document && segments.equals(document.segments);
    }

    @Override
    public int hashCode() {
        return segments.hashCode();
    }

    @Override
    public String toString() {
        return "RichTextDocument" + segments;
    }
}
