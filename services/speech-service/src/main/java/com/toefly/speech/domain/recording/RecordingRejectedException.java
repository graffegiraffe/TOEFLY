package com.toefly.speech.domain.recording;

/** A recording breaks a rule of docs/05 §6.6; the reason names the problem type. */
public class RecordingRejectedException extends RuntimeException {

    public enum Reason {
        TOO_LARGE,
        UNSUPPORTED_AUDIO,
        NOT_UPLOADED,
        DELETED
    }

    private final Reason reason;

    public RecordingRejectedException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
