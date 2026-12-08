package io.github.chamathdilshanc.quizora.document;

import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * The bucket is private; browsers upload through short-lived presigned URLs.
 *
 * <p>Module: document (adapter).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
class DocumentStorage {

    record PresignedUpload(URI url, Instant expiresAt) {}

    record StoredObject(long sizeBytes, String contentType) {}

    private final S3Client s3;
    private final S3Presigner presigner;
    private final QuizoraProperties.Storage settings;

    DocumentStorage(S3Client s3, S3Presigner presigner, QuizoraProperties properties) {
        this.s3 = s3;
        this.presigner = presigner;
        this.settings = properties.storage();
    }

    /** Content type and length are part of the signature, so S3 rejects an upload that differs from what was checked. */
    PresignedUpload presignUpload(String key, String contentType, long sizeBytes) {
        var put = PutObjectRequest.builder()
                .bucket(settings.bucket())
                .key(key)
                .contentType(contentType)
                .contentLength(sizeBytes)
                .build();
        var presigned = presigner.presignPutObject(
                request -> request.signatureDuration(settings.uploadUrlTtl()).putObjectRequest(put));
        return new PresignedUpload(URI.create(presigned.url().toString()), presigned.expiration());
    }

    Optional<StoredObject> stat(String key) {
        try {
            var head =
                    s3.headObject(request -> request.bucket(settings.bucket()).key(key));
            return Optional.of(new StoredObject(head.contentLength(), head.contentType()));
        } catch (NoSuchKeyException ex) {
            return Optional.empty();
        }
    }

    byte[] download(String key) {
        return s3.getObjectAsBytes(request -> request.bucket(settings.bucket()).key(key))
                .asByteArray();
    }
}
