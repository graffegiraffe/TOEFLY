package com.toefly.mockexam.adapter.in.web;

import com.toefly.common.web.Problems;
import com.toefly.mockexam.application.port.in.DependencyUnavailableException;
import com.toefly.mockexam.application.port.in.EntitlementRequiredException;
import com.toefly.mockexam.application.port.in.ExamResultNotReadyException;
import com.toefly.mockexam.application.port.in.ExamSessionActiveException;
import com.toefly.mockexam.application.port.in.NotFoundException;
import com.toefly.mockexam.domain.form.ExamPoolExhaustedException;
import com.toefly.mockexam.domain.session.AttemptTimeExpiredException;
import com.toefly.mockexam.domain.session.ExamModuleLockedException;
import com.toefly.mockexam.domain.session.ExamSessionClosedException;
import com.toefly.mockexam.domain.session.ModuleNotFoundException;
import com.toefly.mockexam.domain.session.SpeakingSkipNotAllowedException;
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

/** Problem types of mockexam-service (docs/05 §3, §6.9). */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class MockexamProblemHandler {

    static final String UPGRADE_URL = "/billing";

    @ExceptionHandler({NotFoundException.class, ModuleNotFoundException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException exception) {
        return respond(HttpStatus.NOT_FOUND, "not-found", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> active(ExamSessionActiveException exception) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "exam-session-active", exception.getMessage());
        problem.setProperty("sessionId", exception.sessionId());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> locked(ExamModuleLockedException exception) {
        return respond(HttpStatus.CONFLICT, "exam-module-locked", "The module is not the current one");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> expired(AttemptTimeExpiredException exception) {
        return respond(HttpStatus.CONFLICT, "attempt-time-expired", "The module time is over");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> closed(ExamSessionClosedException exception) {
        return respond(HttpStatus.CONFLICT, "exam-session-closed", "The exam session is finished or abandoned");
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> notReady(ExamResultNotReadyException exception) {
        return respond(HttpStatus.CONFLICT, "exam-result-not-ready", exception.getMessage());
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> entitlement(EntitlementRequiredException exception) {
        ProblemDetail problem = problem(HttpStatus.FORBIDDEN, "entitlement-required", exception.getMessage());
        problem.setProperty("requiredEntitlement", exception.entitlement());
        problem.setProperty("upgradeUrl", UPGRADE_URL);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> skip(SpeakingSkipNotAllowedException exception) {
        ProblemDetail problem = problem(
                HttpStatus.UNPROCESSABLE_CONTENT,
                "business-rule-violated",
                "Speaking is skipped only in the diagnostic");
        problem.setProperty("rule", "speaking-skip-diagnostic-only");
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> exhausted(ExamPoolExhaustedException exception) {
        ProblemDetail problem =
                problem(HttpStatus.UNPROCESSABLE_CONTENT, "business-rule-violated", exception.getMessage());
        problem.setProperty("rule", "exam-pool-exhausted");
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
    }

    @ExceptionHandler
    ResponseEntity<ProblemDetail> unavailable(DependencyUnavailableException exception) {
        ProblemDetail problem =
                problem(HttpStatus.SERVICE_UNAVAILABLE, "dependency-unavailable", exception.getMessage());
        problem.setProperty("dependency", "practice-service");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "2")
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
