package com.toefly.content.domain.calibration;

/** A first, unaided answer of a learner to an item: ability before the attempt and the outcome. */
public record Response(double theta, boolean correct) {}
