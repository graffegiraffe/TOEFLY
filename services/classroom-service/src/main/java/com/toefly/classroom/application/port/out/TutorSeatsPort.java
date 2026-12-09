package com.toefly.classroom.application.port.out;

import java.util.UUID;

/** billing-service {@code GET /internal/v1/tutors/{tutorId}/seats} (docs/05 §9.3.5); fails closed. */
public interface TutorSeatsPort {

    Seats seats(UUID tutorId);

    record Seats(int seatLimit, int seatsUsed, int seatsFree) {}
}
