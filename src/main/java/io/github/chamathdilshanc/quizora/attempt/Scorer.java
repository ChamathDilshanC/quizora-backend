package io.github.chamathdilshanc.quizora.attempt;

import io.github.chamathdilshanc.quizora.quiz.Question;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Pure function: no I/O, so scoring rules can be tested exhaustively.
 *
 * <p>Module: attempt (domain).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
final class Scorer {

    record Graded(UUID questionId, Integer selectedIndex, boolean correct) {}

    record Result(int score, List<Graded> answers) {}

    private Scorer() {}

    /**
     * @param questions all questions of the quiz
     * @param selected chosen option per question ID; a missing entry means unanswered and counts as incorrect
     */
    static Result score(List<Question> questions, Map<UUID, Integer> selected) {
        var graded = questions.stream()
                .map(question -> {
                    var choice = selected.get(question.id());
                    return new Graded(question.id(), choice, choice != null && choice == question.correctIndex());
                })
                .toList();
        return new Result((int) graded.stream().filter(Graded::correct).count(), graded);
    }
}
