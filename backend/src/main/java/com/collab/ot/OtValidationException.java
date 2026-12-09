package com.collab.ot;

/** Thrown when an operation or document delta is structurally invalid. */
public class OtValidationException extends RuntimeException {
    public OtValidationException(String message) {
        super(message);
    }

    public OtValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
