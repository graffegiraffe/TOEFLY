package com.toefly.speech.domain.recording;

/** Life of a recording (docs/03 §6.7): the audio is deleted after 90 days, the transcript and scores stay. */
public enum RecordingStatus {
    PENDING_UPLOAD,
    UPLOADED,
    PROCESSED,
    EXPIRED
}
