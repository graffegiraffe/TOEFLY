package com.toefly.speech.adapter.out.storage;

import com.toefly.speech.application.port.out.ObjectStoragePort;
import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

/** SeaweedFS / R2 through the AWS S3 API (docs/09 §2.4). */
public class S3ObjectStorageAdapter implements ObjectStoragePort {

    private final S3Client s3;
    private final S3Presigner presigner;
    private final String recordingsBucket;
    private final String audioBucket;
    private final String publicAudioBaseUrl;

    public S3ObjectStorageAdapter(
            S3Client s3,
            S3Presigner presigner,
            String recordingsBucket,
            String audioBucket,
            String publicAudioBaseUrl) {
        this.s3 = s3;
        this.presigner = presigner;
        this.recordingsBucket = recordingsBucket;
        this.audioBucket = audioBucket;
        this.publicAudioBaseUrl = publicAudioBaseUrl.endsWith("/")
                ? publicAudioBaseUrl.substring(0, publicAudioBaseUrl.length() - 1)
                : publicAudioBaseUrl;
    }

    @Override
    public Upload presignPut(String key, String contentType, long sizeBytes, Duration ttl) {
        var request = PutObjectRequest.builder()
                .bucket(recordingsBucket)
                .key(key)
                .contentType(contentType)
                .contentLength(sizeBytes)
                .build();
        String url = presigner
                .presignPutObject(PutObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .putObjectRequest(request)
                        .build())
                .url()
                .toExternalForm();
        return new Upload(url, Map.of("Content-Type", contentType, "Content-Length", Long.toString(sizeBytes)));
    }

    @Override
    public String presignGet(String key, Duration ttl) {
        var request =
                GetObjectRequest.builder().bucket(recordingsBucket).key(key).build();
        return presigner
                .presignGetObject(GetObjectPresignRequest.builder()
                        .signatureDuration(ttl)
                        .getObjectRequest(request)
                        .build())
                .url()
                .toExternalForm();
    }

    @Override
    public ObjectHead head(String key) {
        try {
            var response = s3.headObject(HeadObjectRequest.builder()
                    .bucket(recordingsBucket)
                    .key(key)
                    .build());
            return new ObjectHead(response.contentLength(), Optional.ofNullable(response.contentType()));
        } catch (NoSuchKeyException missing) {
            throw new IllegalStateException("object missing: " + key, missing);
        }
    }

    @Override
    public byte[] readHead(String key, int maxBytes) {
        GetObjectRequest request = GetObjectRequest.builder()
                .bucket(recordingsBucket)
                .key(key)
                .range("bytes=0-" + (maxBytes - 1))
                .build();
        return s3.getObject(request, ResponseTransformer.toBytes()).asByteArray();
    }

    @Override
    public void putAudio(String key, byte[] bytes, String contentType) {
        s3.putObject(
                PutObjectRequest.builder()
                        .bucket(audioBucket)
                        .key(key)
                        .contentType(contentType)
                        .contentLength((long) bytes.length)
                        .build(),
                RequestBody.fromBytes(bytes));
    }

    @Override
    public boolean audioExists(String key) {
        try {
            s3.headObject(
                    HeadObjectRequest.builder().bucket(audioBucket).key(key).build());
            return true;
        } catch (NoSuchKeyException missing) {
            return false;
        }
    }

    @Override
    public String publicAudioUrl(String key) {
        return publicAudioBaseUrl + "/" + key;
    }

    @Override
    public void delete(String key) {
        try {
            s3.deleteObject(DeleteObjectRequest.builder()
                    .bucket(recordingsBucket)
                    .key(key)
                    .build());
        } catch (RuntimeException ignored) {
            // a missing object is fine for cleanup
        }
    }

    @Override
    public void deleteAudio(String key) {
        try {
            s3.deleteObject(
                    DeleteObjectRequest.builder().bucket(audioBucket).key(key).build());
        } catch (RuntimeException ignored) {
            // a missing object is fine for cleanup
        }
    }

    public static URI endpoint(String endpoint) {
        return URI.create(endpoint);
    }
}
