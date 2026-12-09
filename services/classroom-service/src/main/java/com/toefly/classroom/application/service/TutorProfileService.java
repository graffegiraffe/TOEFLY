package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.TutorProfileUseCase;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.application.port.out.TutorProfileRepository;
import com.toefly.classroom.domain.tutor.TutorProfile;
import com.toefly.classroom.domain.tutor.Workspace;
import java.time.Clock;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class TutorProfileService implements TutorProfileUseCase {

    private final TutorProfileRepository profiles;
    private final EnrollmentRepository enrollments;
    private final Access access;
    private final Clock clock;

    public TutorProfileService(
            TutorProfileRepository profiles, EnrollmentRepository enrollments, Access access, Clock clock) {
        this.profiles = profiles;
        this.enrollments = enrollments;
        this.access = access;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public ProfileView get(Caller tutor) {
        Access.requireTutor(tutor);
        return view(tutor, profiles.find(tutor.userId()));
    }

    @Override
    @Transactional
    public ProfileView put(Caller tutor, ProfileChange change, @Nullable Integer expectedVersion) {
        Access.requireTutor(tutor);
        Optional<TutorProfile> existing = profiles.find(tutor.userId());
        if (existing.isEmpty()) {
            TutorProfile created = TutorProfile.create(
                    tutor.userId(), change.displayName(), change.bio(), change.timezone(), clock.instant());
            profiles.insert(created);
            return view(tutor, Optional.of(created));
        }
        TutorProfile profile = existing.get();
        if (expectedVersion == null) {
            throw new ClassroomException(
                    ClassroomException.Kind.PRECONDITION_REQUIRED,
                    "precondition-required",
                    "Send the If-Match header.");
        }
        int version = profile.version();
        if (version != expectedVersion) {
            throw versionMismatch();
        }
        profile.change(change.displayName(), change.bio(), change.timezone(), clock.instant());
        if (!profiles.update(profile, version)) {
            throw versionMismatch();
        }
        return view(tutor, Optional.of(profile));
    }

    /** Name shown to learners: the saved profile, else the name of the account. */
    static String tutorName(Caller tutor, Optional<TutorProfile> profile) {
        return profile.map(TutorProfile::displayName).orElse(tutor.displayName());
    }

    private ProfileView view(Caller tutor, Optional<TutorProfile> profile) {
        Workspace workspace = access.workspace(tutor.userId());
        WorkspaceView workspaceView = new WorkspaceView(
                workspace.state(),
                workspace.seatLimit(),
                enrollments.countActiveByTutor(tutor.userId()),
                workspace.planTierCode());
        return new ProfileView(
                tutor.userId(),
                tutorName(tutor, profile),
                profile.map(TutorProfile::bio).orElse(null),
                profile.map(TutorProfile::timezone).orElse(null),
                profile.isPresent(),
                profile.map(TutorProfile::version).orElse(0),
                workspaceView);
    }

    private static ClassroomException versionMismatch() {
        return new ClassroomException(
                ClassroomException.Kind.PRECONDITION_FAILED,
                "version-mismatch",
                "The profile was changed by another request.");
    }
}
