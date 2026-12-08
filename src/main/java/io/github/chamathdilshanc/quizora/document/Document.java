package io.github.chamathdilshanc.quizora.document;

import java.time.Instant;
import java.util.UUID;

/**
 * A stored document.
 *
 * <p>Module: document (domain).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public record Document(
        UUID id,
        String userId,
        String title,
        String s3Key,
        String contentType,
        long sizeBytes,
        DocumentStatus status,
        String failureReason,
        Instant createdAt) {}
