package io.github.chamathdilshanc.quizora.attempt;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.chamathdilshanc.quizora.quiz.Question;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Scoring rules.
 *
 * <p>Module: attempt (unit test).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
class ScorerTest {

    private final Question first = question(0, 2);
    private final Question second = question(1, 0);
    private final Question third = question(2, 3);

    @Test
    void countsOnlyCorrectChoicesAndTreatsUnansweredAsWrong() {
        var result = Scorer.score(List.of(first, second, third), Map.of(first.id(), 2, second.id(), 1));

        assertThat(result.score()).isEqualTo(1);
        assertThat(result.answers())
                .containsExactly(
                        new Scorer.Graded(first.id(), 2, true),
                        new Scorer.Graded(second.id(), 1, false),
                        new Scorer.Graded(third.id(), null, false));
    }

    @Test
    void ignoresSelectionsForUnknownQuestions() {
        var result = Scorer.score(List.of(first), Map.of(UUID.randomUUID(), 2));

        assertThat(result.score()).isZero();
    }

    private static Question question(int position, int correct) {
        return new Question(UUID.randomUUID(), position, "q", List.of("a", "b", "c", "d"), correct, "e", null, null);
    }
}
