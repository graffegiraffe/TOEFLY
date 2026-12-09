package com.toefly.classroom.application.port.in;

import com.toefly.classroom.domain.tutor.WorkspaceState;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The tutor's own profile and workspace (US-22.01). */
public interface TutorProfileUseCase {

    ProfileView get(Caller tutor);

    /** Creates the profile on the first call; later calls need the version of {@code If-Match}. */
    ProfileView put(Caller tutor, ProfileChange change, @Nullable Integer expectedVersion);

    record ProfileChange(
            String displayName,
            @Nullable String bio,
            @Nullable String timezone) {}

    record ProfileView(
            UUID tutorId,
            String displayName,
            @Nullable String bio,
            @Nullable String timezone,
            boolean configured,
            int version,
            WorkspaceView workspace) {}

    record WorkspaceView(
            WorkspaceState state,
            int seatLimit,
            int seatsUsed,
            @Nullable String planTierCode) {}
}
