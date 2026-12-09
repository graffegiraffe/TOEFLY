package com.toefly.classroom.application.service;

/** Settings of the classroom rules that depend on the environment. */
public record ClassroomSettings(String joinBaseUrl) {

    public String joinUrl(String token) {
        return (joinBaseUrl.endsWith("/") ? joinBaseUrl : joinBaseUrl + "/") + token;
    }
}
