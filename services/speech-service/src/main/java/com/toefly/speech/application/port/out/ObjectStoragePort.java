package com.toefly.speech.application.port.out;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

/** Private recordings bucket and public TTS audio bucket (SeaweedFS locally, R2 in the cluster). */
public interface ObjectStoragePort {

    record Upload(String url, Map<String, String> headers) {}

    record ObjectHead(long sizeBytes, Optional<String> contentType) {}

    Upload presignPut(String key, String contentType, long sizeBytes, Duration ttl);

    String presignGet(String key, Duration ttl);

    ObjectHead head(String key);

    /** First bytes of the object for the WAV header check. */
    byte[] readHead(String key, int maxBytes);

    void putAudio(String key, byte[] bytes, String contentType);

    boolean audioExists(String key);

    String publicAudioUrl(String key);

    void delete(String key);

    void deleteAudio(String key);
}
