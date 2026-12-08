package io.github.chamathdilshanc.quizora.quiz;

import java.util.List;
import java.util.UUID;

/**
 * Contains the correct answer, so it must never be serialized to a client directly. Controllers map it to a view; the
 * answer is exposed only as part of a submitted attempt.
 *
 * <p>Module: quiz (domain).
 *
 * @param sourcePassage text of the supporting chunk, or {@code null} if that chunk no longer exists
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public record Question(
        UUID id,
        int position,
        String text,
        List<String> options,
        int correctIndex,
        String explanation,
        UUID sourceChunkId,
        String sourcePassage) {}
