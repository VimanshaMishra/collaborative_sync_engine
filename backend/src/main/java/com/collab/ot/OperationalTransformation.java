package com.collab.ot;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pure operational transformation implementation for delta-based rich text.
 *
 * <p>Two deltas are transformed against each other using the classic
 * insert/retain/delete component walk. Concurrent inserts at the same position
 * are ordered deterministically by client id (lexicographically smaller id
 * wins the tie), which makes the server and every client converge on the same
 * ordering without a central lock on the edit itself.</p>
 *
 * <p>Inline formatting is carried through transformation as retain attributes.
 * Text convergence is guaranteed; when two users format the exact same range
 * concurrently, the server order acts as last-writer-wins. This is documented
 * explicitly in the README.</p>
 *
 * <p>This class has no Spring, persistence, or transport dependencies and is
 * directly unit-testable.</p>
 */
public final class OperationalTransformation {

    /**
     * Transforms two operations without knowing the full base document length.
     * Both deltas are padded to the longer of their base lengths. Callers that
     * know the document length (the server and the browser) should use the
     * overload below so the results explicitly cover the whole document.
     */
    public TransformResult transform(Delta a, Delta b, String aClientId, String bClientId) {
        return transform(a, b, aClientId, bClientId, Math.max(a.baseLength(), b.baseLength()));
    }

    /**
     * Transforms two concurrent operations that were both created against a
     * document of {@code baseDocumentLength} characters.
     */
    public TransformResult transform(
            Delta a, Delta b, String aClientId, String bClientId, int baseDocumentLength) {
        Objects.requireNonNull(a, "a");
        Objects.requireNonNull(b, "b");

        // Quill client deltas may omit trailing retains. Align both operations
        // to the full base document before the component walk so the
        // transformed operations consume the full post-insert document.
        Delta paddedA = a.padTo(baseDocumentLength);
        Delta paddedB = b.padTo(baseDocumentLength);

        List<Op> aOps = paddedA.ops();
        List<Op> bOps = paddedB.ops();
        int ai = 0;
        int bi = 0;
        int aOffset = 0;
        int bOffset = 0;

        List<Op> aPrime = new ArrayList<>();
        List<Op> bPrime = new ArrayList<>();

        while (ai < aOps.size() || bi < bOps.size()) {
            if (ai >= aOps.size()) {
                bPrime.add(bOps.get(bi));
                bi++;
                continue;
            }
            if (bi >= bOps.size()) {
                aPrime.add(aOps.get(ai));
                ai++;
                continue;
            }

            Op aOp = aOps.get(ai);
            Op bOp = bOps.get(bi);

            if (aOp.isInsert() && bOp.isInsert()) {
                if (insertAFirst(aClientId, bClientId)) {
                    aPrime.add(aOp);
                    bPrime.add(Op.retain(aOp.length()));
                    ai++;
                } else {
                    bPrime.add(bOp);
                    aPrime.add(Op.retain(bOp.length()));
                    bi++;
                }
                continue;
            }
            if (aOp.isInsert()) {
                aPrime.add(aOp);
                bPrime.add(Op.retain(aOp.length()));
                ai++;
                continue;
            }
            if (bOp.isInsert()) {
                bPrime.add(bOp);
                aPrime.add(Op.retain(bOp.length()));
                bi++;
                continue;
            }

            int aRemaining = aOp.length() - aOffset;
            int bRemaining = bOp.length() - bOffset;
            int consumed = Math.min(aRemaining, bRemaining);

            if (aOp.isDelete() && bOp.isDelete()) {
                // Both sides delete the same characters; neither prime needs an op.
            } else if (aOp.isDelete()) {
                aPrime.add(Op.delete(consumed));
            } else if (bOp.isDelete()) {
                bPrime.add(Op.delete(consumed));
            } else {
                // Both sides retain the same range. Merge their formatting so
                // concurrent formatting converges instead of silently dropping
                // one user's attributes. Conflicting values are resolved by
                // client id, consistently on both sides.
                java.util.Map<String, Object> merged =
                        mergeRetainAttributes(aOp.attributes(), bOp.attributes(), aClientId, bClientId);
                aPrime.add(Op.retain(consumed, merged));
                bPrime.add(Op.retain(consumed, merged));
            }

            aOffset += consumed;
            bOffset += consumed;
            if (aOffset == aOp.length()) {
                ai++;
                aOffset = 0;
            }
            if (bOffset == bOp.length()) {
                bi++;
                bOffset = 0;
            }
        }

        // Pad both results so each transformed operation explicitly covers the
        // full document produced by the operation it is applied after. This
        // gives the server and clients a simple invariant:
        // aPrime.baseLength == paddedB.targetLength and vice versa.
        Delta aResult = Delta.of(aPrime).padTo(paddedB.targetLength());
        Delta bResult = Delta.of(bPrime).padTo(paddedA.targetLength());
        return new TransformResult(aResult, bResult);
    }

    /**
     * A deterministic total order for concurrent inserts at the same index.
     * A missing id loses the tie (server-side defensive fallback).
     */
    private boolean insertAFirst(String aClientId, String bClientId) {
        if (aClientId == null) {
            return false;
        }
        if (bClientId == null) {
            return true;
        }
        return aClientId.compareTo(bClientId) <= 0;
    }

    /**
     * Builds a single attribute map that both transformed operations can apply
     * to the overlapping range. Non-conflicting keys from either side survive;
     * conflicting keys are won by the lexicographically larger client id.
     * Null values are retained because they mean "remove this attribute".
     */
    private java.util.Map<String, Object> mergeRetainAttributes(
            java.util.Map<String, Object> aAttributes,
            java.util.Map<String, Object> bAttributes,
            String aClientId,
            String bClientId) {
        if (aAttributes.isEmpty() && bAttributes.isEmpty()) {
            return java.util.Map.of();
        }
        boolean aWinsConflicts = aClientId == null
                || (bClientId != null && aClientId.compareTo(bClientId) > 0);
        java.util.Map<String, Object> merged = new java.util.LinkedHashMap<>(aAttributes);
        bAttributes.forEach((key, value) -> {
            if (!merged.containsKey(key)) {
                merged.put(key, value);
            } else if (!java.util.Objects.equals(merged.get(key), value) && !aWinsConflicts) {
                merged.put(key, value);
            }
        });
        return merged;
    }
}
