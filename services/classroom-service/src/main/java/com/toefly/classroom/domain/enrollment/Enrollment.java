package com.toefly.classroom.domain.enrollment;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A learner connected to a tutor (US-22.03, docs/03 §6.12). {@code ACTIVE} gives the tutor access to the learner's
 * data (INV-CLS-05); {@code ENDED} takes it away at once and is final.
 */
public final class Enrollment {

    private final UUID id;
    private final UUID tutorId;
    private final UUID studentId;
    private final UUID invitationId;
    private EnrollmentStatus status;
    private final Consent consent;
    private final String tutorName;
    private final String studentName;
    private final @Nullable String studentEmail;
    private final Instant startedAt;
    private @Nullable Instant endedAt;
    private @Nullable EndedBy endedBy;

    public Enrollment(
            UUID id,
            UUID tutorId,
            UUID studentId,
            UUID invitationId,
            EnrollmentStatus status,
            Consent consent,
            String tutorName,
            String studentName,
            @Nullable String studentEmail,
            Instant startedAt,
            @Nullable Instant endedAt,
            @Nullable EndedBy endedBy) {
        this.id = id;
        this.tutorId = tutorId;
        this.studentId = studentId;
        this.invitationId = invitationId;
        this.status = status;
        this.consent = consent;
        this.tutorName = tutorName;
        this.studentName = studentName;
        this.studentEmail = studentEmail;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
        this.endedBy = endedBy;
    }

    /** INV-CLS-03: a tutor never joins their own invitation. */
    public static Enrollment start(
            UUID id,
            UUID tutorId,
            String tutorName,
            UUID studentId,
            String studentName,
            @Nullable String studentEmail,
            UUID invitationId,
            Instant now) {
        if (tutorId.equals(studentId)) {
            throw new DomainRuleException("tutor-cannot-join", "Tutor accounts can't join as students.");
        }
        return new Enrollment(
                id,
                tutorId,
                studentId,
                invitationId,
                EnrollmentStatus.ACTIVE,
                new Consent(DataScope.all(), now, Consent.POLICY_VERSION),
                tutorName,
                studentName,
                studentEmail,
                now,
                null,
                null);
    }

    /** The learner left, the tutor removed them, or the system ended the link (US-22.07, US-26.02, US-26.03). */
    public void end(EndedBy by, Instant now) {
        if (status == EnrollmentStatus.ENDED) {
            throw new DomainRuleException("enrollment-ended", "This tutoring has already ended.");
        }
        status = EnrollmentStatus.ENDED;
        endedAt = now;
        endedBy = by;
    }

    public boolean active() {
        return status == EnrollmentStatus.ACTIVE;
    }

    public boolean between(UUID tutor, UUID student) {
        return tutorId.equals(tutor) && studentId.equals(student);
    }

    public UUID id() {
        return id;
    }

    public UUID tutorId() {
        return tutorId;
    }

    public UUID studentId() {
        return studentId;
    }

    public UUID invitationId() {
        return invitationId;
    }

    public EnrollmentStatus status() {
        return status;
    }

    public Consent consent() {
        return consent;
    }

    public String tutorName() {
        return tutorName;
    }

    public String studentName() {
        return studentName;
    }

    public @Nullable String studentEmail() {
        return studentEmail;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public @Nullable Instant endedAt() {
        return endedAt;
    }

    public @Nullable EndedBy endedBy() {
        return endedBy;
    }
}
