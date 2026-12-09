package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.ExportUseCase;
import com.toefly.classroom.application.port.out.CommentThreadRepository;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.application.port.out.TutorProfileRepository;
import com.toefly.classroom.application.port.out.WorkspaceRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ExportService implements ExportUseCase {

    private final TutorProfileRepository profiles;
    private final EnrollmentRepository enrollments;
    private final CommentThreadRepository threads;
    private final WorkspaceRepository workspaces;

    public ExportService(
            TutorProfileRepository profiles,
            EnrollmentRepository enrollments,
            CommentThreadRepository threads,
            WorkspaceRepository workspaces) {
        this.profiles = profiles;
        this.enrollments = enrollments;
        this.threads = threads;
        this.workspaces = workspaces;
    }

    @Override
    @Transactional(readOnly = true)
    public UserData export(UUID userId) {
        return new UserData(
                userId,
                profiles.find(userId).orElse(null),
                workspaces.find(userId).orElse(null),
                enrollments.countActiveByTutor(userId),
                enrollments.listByUser(userId),
                threads.listByAuthor(userId));
    }
}
