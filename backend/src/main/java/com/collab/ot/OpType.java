package com.collab.ot;

/**
 * The three primitive operation types supported by the delta-based OT model.
 * A rich-text document is stored as a sequence of inserts; edits are expressed
 * as insert / retain / delete deltas (the Quill Delta model).
 */
public enum OpType {
    INSERT,
    RETAIN,
    DELETE
}
