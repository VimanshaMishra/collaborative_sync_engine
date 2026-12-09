package com.collab.ot;

/**
 * Result of transforming two concurrent deltas. {@code aPrime} must be applied
 * after {@code b}, and {@code bPrime} after {@code a}; both converge to the same
 * document state (TP1 for text operations).
 */
public record TransformResult(Delta aPrime, Delta bPrime) {
}
