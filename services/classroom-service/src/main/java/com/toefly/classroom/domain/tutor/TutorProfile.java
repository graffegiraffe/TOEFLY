package com.toefly.classroom.domain.tutor;

import com.toefly.classroom.domain.shared.DomainRuleException;
import com.toefly.classroom.domain.shared.Texts;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** How students see the tutor (AC-22.01.1): name, short bio, time zone. */
public final class TutorProfile {

    public static final int NAME_LENGTH = 100;
    public static final int BIO_LENGTH = 300;

    private final UUID tutorId;
    private String displayName;
    private @Nullable String bio;
    private @Nullable String timezone;
    private int version;
    private final Instant createdAt;
    private Instant updatedAt;

    public TutorProfile(
            UUID tutorId,
            String displayName,
            @Nullable String bio,
            @Nullable String timezone,
            int version,
            Instant createdAt,
            Instant updatedAt) {
        this.tutorId = tutorId;
        this.displayName = displayName;
        this.bio = bio;
        this.timezone = timezone;
        this.version = version;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static TutorProfile create(
            UUID tutorId, String displayName, @Nullable String bio, @Nullable String timezone, Instant now) {
        TutorProfile profile = new TutorProfile(tutorId, "", null, null, 0, now, now);
        profile.apply(displayName, bio, timezone);
        return profile;
    }

    /** Changes the profile and moves its version on. */
    public void change(String displayName, @Nullable String bio, @Nullable String timezone, Instant now) {
        apply(displayName, bio, timezone);
        version++;
        updatedAt = now;
    }

    private void apply(String name, @Nullable String about, @Nullable String zone) {
        this.displayName = Texts.required(name, NAME_LENGTH, "displayName");
        this.bio = Texts.optional(about, BIO_LENGTH, "bio");
        String cleanedZone = Texts.optional(zone, 50, "timezone");
        if (cleanedZone != null) {
            try {
                ZoneId.of(cleanedZone);
            } catch (DateTimeException invalid) {
                throw new DomainRuleException("validation-failed", "timezone is not an IANA time zone.");
            }
        }
        this.timezone = cleanedZone;
    }

    public UUID tutorId() {
        return tutorId;
    }

    public String displayName() {
        return displayName;
    }

    public @Nullable String bio() {
        return bio;
    }

    public @Nullable String timezone() {
        return timezone;
    }

    public int version() {
        return version;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }
}
