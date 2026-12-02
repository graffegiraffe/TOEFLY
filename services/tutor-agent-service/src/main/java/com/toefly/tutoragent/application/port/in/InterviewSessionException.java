package com.toefly.tutoragent.application.port.in;

/** Refused start or read of an interview session (docs/05 §6, docs/06 §5.9). */
public class InterviewSessionException extends RuntimeException {

    private final String slug;
    private final int status;

    public InterviewSessionException(int status, String slug, String detail) {
        super(detail);
        this.status = status;
        this.slug = slug;
    }

    public String slug() {
        return slug;
    }

    public int status() {
        return status;
    }

    public static InterviewSessionException notFound() {
        return new InterviewSessionException(404, "not-found", "The interview session does not exist.");
    }

    public static InterviewSessionException audioUnavailable() {
        return new InterviewSessionException(
                409, "interview-audio-unavailable", "Interview audio is still being synthesized.");
    }

    public static InterviewSessionException notInterview() {
        return new InterviewSessionException(422, "business-rule-violated", "The item set is not TAKE_AN_INTERVIEW.");
    }
}
