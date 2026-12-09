package com.toefly.mockexam.application.port.in;

/** Scheduled work of the service (docs/03 INV-EXM-02, docs/12 stage 7 decision 1). */
public interface ExamJobsUseCase {

    /** Submits the modules past their deadline with the answers accepted so far; returns how many. */
    int submitExpiredModules();

    /** Marks sessions left in progress for 24 hours ABANDONED; returns how many. */
    int abandonStaleSessions();

    /** Mirrors the code catalogue of exam forms to the database and activates the forms in use. */
    void syncForms();
}
