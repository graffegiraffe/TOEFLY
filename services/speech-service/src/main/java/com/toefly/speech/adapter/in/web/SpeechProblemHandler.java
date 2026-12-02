package com.toefly.speech.adapter.in.web;

import com.toefly.common.web.Problems;
import com.toefly.speech.application.port.in.NotFoundException;
import com.toefly.speech.domain.recording.RecordingRejectedException;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Problem mapping for the recordings and speech APIs (docs/05 §6.6). */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class SpeechProblemHandler {

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notFound(NotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(problem(HttpStatus.NOT_FOUND, "not-found", exception.getMessage()));
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(problem(HttpStatus.BAD_REQUEST, "validation-failed", exception.getMessage()));
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unavailable(IllegalStateException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(problem(HttpStatus.SERVICE_UNAVAILABLE, "service-unavailable", exception.getMessage()));
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> missingHeader(MissingRequestHeaderException exception) {
        String header = exception.getHeaderName().toLowerCase(Locale.ROOT);
        String slug = "idempotency-key".equals(header) ? "idempotency-key-required" : "validation-failed";
        HttpStatus status =
                slug.equals("validation-failed") ? HttpStatus.BAD_REQUEST : HttpStatus.PRECONDITION_REQUIRED;
        return ResponseEntity.status(status)
                .body(problem(status, slug, "Send the " + exception.getHeaderName() + " header."));
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> rejected(RecordingRejectedException exception) {
        HttpStatus status = switch (exception.reason()) {
            case TOO_LARGE -> HttpStatus.PAYLOAD_TOO_LARGE;
            case UNSUPPORTED_AUDIO -> HttpStatus.UNSUPPORTED_MEDIA_TYPE;
            case NOT_UPLOADED -> HttpStatus.CONFLICT;
            case DELETED -> HttpStatus.GONE;
        };
        String slug = switch (exception.reason()) {
            case TOO_LARGE -> "recording-too-large";
            case UNSUPPORTED_AUDIO -> "unsupported-audio";
            case NOT_UPLOADED -> "recording-not-uploaded";
            case DELETED -> "recording-deleted";
        };
        return ResponseEntity.status(status).body(problem(status, slug, exception.getMessage()));
    }

    private static ProblemDetail problem(HttpStatus status, String slug, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(Problems.type(slug));
        problem.setTitle(Problems.title(slug));
        problem.setProperty("code", Problems.code(slug));
        return problem;
    }
}
