package com.toefly.notification.adapter.in.web;

/** {@code If-Match} is missing on a change that needs it (428). */
class PreconditionRequiredException extends RuntimeException {

    PreconditionRequiredException() {
        super("Send the If-Match header with the ETag of the version you change.");
    }
}
