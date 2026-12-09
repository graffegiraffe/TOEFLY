package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.adapter.in.web.api.TutorProfileApi;
import com.toefly.classroom.adapter.in.web.dto.TutorProfile;
import com.toefly.classroom.adapter.in.web.dto.TutorProfileRequest;
import com.toefly.classroom.application.port.in.TutorProfileUseCase;
import com.toefly.classroom.application.port.in.TutorProfileUseCase.ProfileChange;
import com.toefly.classroom.application.port.in.TutorProfileUseCase.ProfileView;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** The tutor's own profile and workspace (US-22.01). */
@RestController
@PreAuthorize("hasRole('TUTOR')")
public class TutorProfileController implements TutorProfileApi {

    private final TutorProfileUseCase profiles;
    private final CurrentCaller caller;

    public TutorProfileController(TutorProfileUseCase profiles, CurrentCaller caller) {
        this.profiles = profiles;
        this.caller = caller;
    }

    @Override
    public ResponseEntity<TutorProfile> getTutorProfile() {
        return respond(profiles.get(caller.get()));
    }

    @Override
    public ResponseEntity<TutorProfile> putTutorProfile(TutorProfileRequest request, @Nullable String ifMatch) {
        Integer version = ETags.version(ifMatch);
        ProfileChange change = new ProfileChange(request.getDisplayName(), request.getBio(), request.getTimezone());
        return respond(profiles.put(caller.get(), change, version));
    }

    private static ResponseEntity<TutorProfile> respond(ProfileView view) {
        return ResponseEntity.ok().eTag(ETags.of(view.version())).body(ClassroomDtoMapper.profile(view));
    }
}
