package com.toefly.notification.adapter.in.web;

import com.toefly.common.web.InvalidCursorException;
import com.toefly.common.web.Problems;
import com.toefly.notification.application.port.in.NotFoundException;
import com.toefly.notification.application.port.in.VersionMismatchException;
import com.toefly.notification.domain.template.InvalidTemplateException;
import java.time.format.DateTimeParseException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Problem types of notification-service (docs/05 §3, §6.13). */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class NotificationProblemHandler {

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notFound(NotFoundException exception) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND, "not-found", exception.getMessage());
        problem.setProperty("resourceType", exception.resourceType());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> stale(VersionMismatchException exception) {
        return respond(HttpStatus.PRECONDITION_FAILED, "precondition-failed", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> missingVersion(PreconditionRequiredException exception) {
        return respond(HttpStatus.PRECONDITION_REQUIRED, "precondition-required", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> template(InvalidTemplateException exception) {
        return respond(HttpStatus.UNPROCESSABLE_CONTENT, "business-rule-violated", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> cursor(InvalidCursorException exception) {
        return respond(HttpStatus.BAD_REQUEST, "validation-failed", "The cursor is not valid.");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> time(DateTimeParseException exception) {
        return respond(HttpStatus.BAD_REQUEST, "validation-failed", "Times are HH:mm.");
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
