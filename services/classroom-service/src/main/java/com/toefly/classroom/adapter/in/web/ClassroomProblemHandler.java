package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.DependencyUnavailableException;
import com.toefly.classroom.domain.shared.DomainRuleException;
import com.toefly.common.web.Problems;
import java.util.Locale;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Problem types of classroom-service (docs/05 §3, §6.11). */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class ClassroomProblemHandler {

    @ExceptionHandler
    ResponseEntity<ProblemDetail> refused(ClassroomException exception) {
        HttpStatus status = switch (exception.kind()) {
            case BAD_REQUEST -> HttpStatus.BAD_REQUEST;
            case FORBIDDEN -> HttpStatus.FORBIDDEN;
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case CONFLICT -> HttpStatus.CONFLICT;
            case PRECONDITION_FAILED -> HttpStatus.PRECONDITION_FAILED;
            case PRECONDITION_REQUIRED -> HttpStatus.PRECONDITION_REQUIRED;
            case UNPROCESSABLE -> HttpStatus.UNPROCESSABLE_CONTENT;
            case TOO_MANY_REQUESTS -> HttpStatus.TOO_MANY_REQUESTS;
            case UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        ProblemDetail problem = problem(status, exception.code(), exception.getMessage());
        exception.properties().forEach(problem::setProperty);
        ResponseEntity.BodyBuilder response = ResponseEntity.status(status);
        if (exception.retryAfterSeconds() != null) {
            response.header(HttpHeaders.RETRY_AFTER, String.valueOf(exception.retryAfterSeconds()));
        }
        return response.body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> rule(DomainRuleException exception) {
        HttpStatus status = switch (exception.code()) {
            case "validation-failed" -> HttpStatus.BAD_REQUEST;
            case "forbidden", "tutor-cannot-join", "not-your-student" -> HttpStatus.FORBIDDEN;
            case "not-found" -> HttpStatus.NOT_FOUND;
            default -> HttpStatus.CONFLICT;
        };
        return respond(status, exception.code(), exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unavailable(DependencyUnavailableException exception) {
        ProblemDetail problem =
                problem(HttpStatus.SERVICE_UNAVAILABLE, "dependency-unavailable", exception.getMessage());
        problem.setProperty("dependency", exception.dependency());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "5")
                .body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> badRequest(IllegalArgumentException exception) {
        return respond(HttpStatus.BAD_REQUEST, "validation-failed", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> missingHeader(MissingRequestHeaderException exception) {
        String header = exception.getHeaderName().toLowerCase(Locale.ROOT);
        if ("idempotency-key".equals(header)) {
            return respond(
                    HttpStatus.PRECONDITION_REQUIRED, "idempotency-key-required", "Send the Idempotency-Key header.");
        }
        return respond(
                HttpStatus.BAD_REQUEST, "validation-failed", "Send the " + exception.getHeaderName() + " header.");
    }

    private static ResponseEntity<ProblemDetail> respond(HttpStatus status, String slug, String detail) {
        return ResponseEntity.status(status).body(problem(status, slug, detail));
    }

    private static ProblemDetail problem(HttpStatus status, String slug, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(Problems.type(slug));
        problem.setTitle(Problems.title(slug));
        problem.setProperty("code", Problems.code(slug));
        return problem;
    }
}
