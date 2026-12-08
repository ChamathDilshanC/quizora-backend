package io.github.chamathdilshanc.quizora.quiz;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.chamathdilshanc.quizora.ai.QuestionGenerator.Candidate;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * Validation of untrusted model output and passage spreading.
 *
 * <p>Module: quiz (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class McqValidatorTest {

    private static final List<String> OPTIONS = List.of("one", "two", "three", "four");

    private final McqValidator validator = new McqValidator();

    @Test
    void keepsValidCandidatesAndTrimsThem() {
        var accepted = validator.accept(
                List.of(new Candidate("  Why? ", List.of(" a", "b ", "c", "d"), 3, " Because. ", 2)),
                2,
                new HashSet<>());

        assertThat(accepted).containsExactly(new Candidate("Why?", List.of("a", "b", "c", "d"), 3, "Because.", 2));
    }

    @Test
    void rejectsEveryKindOfBrokenCandidate() {
        var broken = Arrays.asList(
                null,
                candidate(" ", OPTIONS, 0, "e", 1),
                candidate("q1", null, 0, "e", 1),
                candidate("q2", List.of("a", "b", "c"), 0, "e", 1),
                candidate("q3", List.of("a", "b", "c", "A "), 0, "e", 1),
                candidate("q4", List.of("a", "b", "c", ""), 0, "e", 1),
                candidate("q5", OPTIONS, 4, "e", 1),
                candidate("q6", OPTIONS, -1, "e", 1),
                candidate("q7", OPTIONS, 0, null, 1),
                candidate("q8", OPTIONS, 0, "e", 0),
                candidate("q9", OPTIONS, 0, "e", 3),
                candidate("q10\u0000", OPTIONS, 0, "e", 1),
                candidate("x".repeat(601), OPTIONS, 0, "e", 1));

        assertThat(validator.accept(broken, 2, new HashSet<>())).isEmpty();
    }

    @Test
    void rejectsRepeatedQuestionsAcrossCalls() {
        var seen = new HashSet<String>();
        validator.accept(List.of(candidate("What is ATP?", OPTIONS, 0, "e", 1)), 1, seen);

        assertThat(validator.accept(List.of(candidate("what  is atp?", OPTIONS, 0, "e", 1)), 1, seen))
                .isEmpty();
    }

    @Test
    void spreadPicksPassagesFromTheWholeDocument() {
        var ids = IntStream.range(0, 100).mapToObj(i -> new UUID(0, i)).toList();

        var picked = PassageSelector.spread(ids, 4, 0.999);

        assertThat(picked).containsExactly(new UUID(0, 24), new UUID(0, 49), new UUID(0, 74), new UUID(0, 99));
        assertThat(PassageSelector.spread(ids.subList(0, 3), 4, 0.5)).hasSize(3);
    }

    private static Candidate candidate(String question, List<String> options, int correct, String why, int passage) {
        return new Candidate(question, options, correct, why, passage);
    }
}
