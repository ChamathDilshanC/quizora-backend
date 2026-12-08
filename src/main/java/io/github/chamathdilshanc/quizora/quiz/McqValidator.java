package io.github.chamathdilshanc.quizora.quiz;

import io.github.chamathdilshanc.quizora.ai.QuestionGenerator.Candidate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Model output is untrusted: a structured-output schema constrains its shape, not its content.
 *
 * <p>Module: quiz (domain).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
class McqValidator {

    static final int OPTION_COUNT = 4;
    private static final int MAX_QUESTION_CHARS = 600;
    private static final int MAX_OPTION_CHARS = 400;
    private static final int MAX_EXPLANATION_CHARS = 1500;

    /**
     * @param candidates raw model output
     * @param passageCount number of passages the model was given
     * @param seenQuestions normalized texts of already accepted questions; accepted ones are added to it
     * @return the usable candidates, trimmed, in their original order
     */
    List<Candidate> accept(List<Candidate> candidates, int passageCount, Set<String> seenQuestions) {
        var accepted = new ArrayList<Candidate>();
        for (var candidate : candidates) {
            if (candidate == null
                    || !isText(candidate.question(), MAX_QUESTION_CHARS)
                    || !isText(candidate.explanation(), MAX_EXPLANATION_CHARS)
                    || !hasValidOptions(candidate.options())
                    || candidate.correctIndex() < 0
                    || candidate.correctIndex() >= OPTION_COUNT
                    || candidate.sourcePassage() < 1
                    || candidate.sourcePassage() > passageCount
                    || !seenQuestions.add(normalize(candidate.question()))) {
                continue;
            }
            accepted.add(new Candidate(
                    candidate.question().strip(),
                    candidate.options().stream().map(String::strip).toList(),
                    candidate.correctIndex(),
                    candidate.explanation().strip(),
                    candidate.sourcePassage()));
        }
        return accepted;
    }

    private static boolean hasValidOptions(List<String> options) {
        return options != null
                && options.size() == OPTION_COUNT
                && options.stream().allMatch(option -> isText(option, MAX_OPTION_CHARS))
                && options.stream()
                                .map(McqValidator::normalize)
                                .collect(Collectors.toSet())
                                .size()
                        == OPTION_COUNT;
    }

    /** NUL cannot be stored in PostgreSQL text, so it disqualifies the candidate here rather than failing the insert. */
    private static boolean isText(String value, int maxChars) {
        return value != null && !value.isBlank() && value.length() <= maxChars && value.indexOf('\0') < 0;
    }

    private static String normalize(String value) {
        return value.strip().replaceAll("\s+", " ").toLowerCase(Locale.ROOT);
    }
}
