package io.github.chamathdilshanc.quizora.quiz;

import java.time.Instant;
import java.util.UUID;

/**
 * A quiz generated from one document.
 *
 * <p>Module: quiz (domain).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public record Quiz(
        UUID id,
        String userId,
        UUID documentId,
        String topic,
        Difficulty difficulty,
        int requestedCount,
        int questionCount,
        QuizStatus status,
        String failureReason,
        Instant createdAt) {}
