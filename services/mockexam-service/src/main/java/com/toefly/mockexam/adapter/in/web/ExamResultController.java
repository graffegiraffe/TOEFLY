package com.toefly.mockexam.adapter.in.web;

import com.toefly.mockexam.adapter.in.web.api.ExamResultsApi;
import com.toefly.mockexam.adapter.in.web.dto.ExamKind;
import com.toefly.mockexam.adapter.in.web.dto.ExamResult;
import com.toefly.mockexam.adapter.in.web.dto.ExamResultPage;
import com.toefly.mockexam.application.port.in.ExamResultUseCase;
import com.toefly.mockexam.application.port.in.ExamResultUseCase.ResultView;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.Page;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** Results of diagnostics and mock exams (docs/05 §6.9). */
@RestController
@PreAuthorize("hasRole('STUDENT')")
public class ExamResultController implements ExamResultsApi {

    private final ExamResultUseCase results;
    private final CurrentUser currentUser;
    private final ExamDtoMapper mapper;

    public ExamResultController(ExamResultUseCase results, CurrentUser currentUser, ExamDtoMapper mapper) {
        this.results = results;
        this.currentUser = currentUser;
        this.mapper = mapper;
    }

    @Override
    public ResponseEntity<ExamResult> getExamResult(UUID sessionId) {
        return ResponseEntity.ok(mapper.result(results.result(currentUser.id(), sessionId)));
    }

    @Override
    public ResponseEntity<ExamResultPage> listExamResults(
            @Nullable ExamKind kind, Integer limit, @Nullable String cursor) {
        Page<ResultView> page = results.list(
                currentUser.id(),
                kind == null ? null : com.toefly.mockexam.domain.exam.ExamKind.valueOf(kind.getValue()),
                cursor,
                limit);
        return ResponseEntity.ok(new ExamResultPage()
                .items(page.items().stream().map(mapper::result).toList())
                .nextCursor(page.nextCursor()));
    }
}
