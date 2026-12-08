package io.github.chamathdilshanc.quizora.attempt;

import java.time.Instant;
import java.util.UUID;

/**
 * A stored attempt.
 *
 * <p>Module: attempt (domain).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
record Attempt(
        UUID id,
        UUID quizId,
        UUID documentId,
        String documentTitle,
        String topic,
        int score,
        int total,
        Instant submittedAt) {}
