package io.github.chamathdilshanc.quizora.ai;

import java.util.List;

/**
 * Generates candidate questions. Output is untrusted and must be validated by the caller.
 *
 * <p>Module: ai.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public interface QuestionGenerator {

    /**
     * @param passages source material, numbered from 1 in the order given
     * @param count how many questions are wanted
     * @param difficulty {@code EASY}, {@code MEDIUM} or {@code HARD}
     * @param topic optional focus, may be {@code null}
     * @param alreadyAsked question texts that must not be repeated
     */
    record Request(List<String> passages, int count, String difficulty, String topic, List<String> alreadyAsked) {}

    /**
     * A candidate question as returned by the model.
     *
     * @param sourcePassage 1-based number of the supporting passage
     */
    record Candidate(String question, List<String> options, int correctIndex, String explanation, int sourcePassage) {}

    /**
     * @return candidates, possibly fewer than requested or empty
     * @throws AiException when the model call fails
     */
    List<Candidate> generate(Request request);
}
