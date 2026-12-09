package com.toefly.contentfactory.adapter.in.web;

import com.toefly.common.web.Problems;
import com.toefly.contentfactory.application.port.in.NotFoundException;
import com.toefly.contentfactory.domain.job.JobNotRetryableException;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Problem types of content-factory (docs/05 §3, §6.3). */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class FactoryProblemHandler {

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notFound(NotFoundException exception) {
        return respond(HttpStatus.NOT_FOUND, "not-found", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notRetryable(JobNotRetryableException exception) {
        return respond(HttpStatus.CONFLICT, "generation-job-not-retryable", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> badRequest(IllegalArgumentException exception) {
        return respond(HttpStatus.BAD_REQUEST, "validation-failed", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> missingHeader(MissingRequestHeaderException exception) {
        if ("idempotency-key".equals(exception.getHeaderName().toLowerCase(Locale.ROOT))) {
            return respond(
                    HttpStatus.PRECONDITION_REQUIRED, "idempotency-key-required", "Send the Idempotency-Key header.");
        }
        return respond(
                HttpStatus.BAD_REQUEST, "validation-failed", "Send the " + exception.getHeaderName() + " header.");
    }

    private static ResponseEntity<ProblemDetail> respond(HttpStatus status, String slug, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(Problems.type(slug));
        problem.setTitle(Problems.title(slug));
        problem.setProperty("code", Problems.code(slug));
        return ResponseEntity.status(status).body(problem);
    }
}
