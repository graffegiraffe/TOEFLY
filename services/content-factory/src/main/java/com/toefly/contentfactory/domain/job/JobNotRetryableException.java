package com.toefly.contentfactory.domain.job;

import java.util.UUID;

/** Only a finished job with failed or rejected slots can be retried. */
public class JobNotRetryableException extends RuntimeException {

    public JobNotRetryableException(UUID jobId, GenerationJobStatus status) {
        super("Job " + jobId + " is " + status + "; only FAILED or PARTIAL jobs are retried.");
    }
}
