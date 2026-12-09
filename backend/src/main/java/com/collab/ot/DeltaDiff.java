package com.collab.ot;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Computes a delta that transforms one rich-text document into another.
 * Used by document restore and whole-document REST updates so every content
 * change flows through the same OT pipeline and reaches connected clients.
 */
public final class DeltaDiff {

    private DeltaDiff() {
    }

    public static Delta between(RichTextDocument from, RichTextDocument to) {
        List<RichTextDocument.Segment> fromSegments = from.segments();
        List<RichTextDocument.Segment> toSegments = to.segments();

        int prefixSegments = 0;
        while (prefixSegments < fromSegments.size()
                && prefixSegments < toSegments.size()
                && fromSegments.get(prefixSegments).equals(toSegments.get(prefixSegments))) {
            prefixSegments++;
        }

        int suffixSegments = 0;
        while (suffixSegments < fromSegments.size() - prefixSegments
                && suffixSegments < toSegments.size() - prefixSegments
                && fromSegments.get(fromSegments.size() - 1 - suffixSegments)
                        .equals(toSegments.get(toSegments.size() - 1 - suffixSegments))) {
            suffixSegments++;
        }

        int prefixLength = textLength(fromSegments.subList(0, prefixSegments));
        int suffixLength = textLength(fromSegments.subList(fromSegments.size() - suffixSegments, fromSegments.size()));
        int fromMiddleLength = from.length() - prefixLength - suffixLength;
        int toMiddleLength = to.length() - prefixLength - suffixLength;

        List<Op> ops = new ArrayList<>();
        if (prefixLength > 0) {
            ops.add(Op.retain(prefixLength));
        }
        if (fromMiddleLength > 0) {
            ops.add(Op.delete(fromMiddleLength));
        }
        for (RichTextDocument.Segment segment : toSegments.subList(prefixSegments, toSegments.size() - suffixSegments)) {
            ops.add(Op.insert(segment.text(), segment.attributes()));
        }
        if (suffixLength > 0) {
            ops.add(Op.retain(suffixLength));
        }
        return Delta.of(ops);
    }

    private static int textLength(List<RichTextDocument.Segment> segments) {
        return segments.stream().mapToInt(segment -> segment.text().length()).sum();
    }

    /** Convenience overload for tests and services that work with deltas. */
    public static Delta between(Delta from, Delta to) {
        return between(RichTextDocument.fromDelta(from), RichTextDocument.fromDelta(to));
    }

    /** Builds a full-document replacement delta (delete all, insert all). */
    public static Delta replaceAll(RichTextDocument from, RichTextDocument to) {
        List<Op> ops = new ArrayList<>();
        if (from.length() > 0) {
            ops.add(Op.delete(from.length()));
        }
        for (RichTextDocument.Segment segment : to.segments()) {
            ops.add(Op.insert(segment.text(), segment.attributes()));
        }
        return Delta.of(ops);
    }

    static Map<String, Object> emptyAttributes() {
        return Map.of();
    }
}
