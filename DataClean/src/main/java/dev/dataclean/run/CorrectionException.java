package dev.dataclean.run;

/** A correction request that cannot be served. The API layer decides the HTTP status from {@link #reason()}. */
public class CorrectionException extends RuntimeException {
    public enum Reason { NOT_FOUND, NOT_RETAINED, EXPIRED, INVALID_ROW, TOO_LARGE }

    private final Reason reason;

    public CorrectionException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
