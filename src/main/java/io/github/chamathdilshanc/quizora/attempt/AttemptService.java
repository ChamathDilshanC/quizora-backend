package io.github.chamathdilshanc.quizora.attempt;

import io.github.chamathdilshanc.quizora.common.ApiException;
import io.github.chamathdilshanc.quizora.common.PageResponse;
import io.github.chamathdilshanc.quizora.quiz.Question;
import io.github.chamathdilshanc.quizora.quiz.QuizService;
import io.github.chamathdilshanc.quizora.quiz.QuizStatus;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Submitting attempts and reading history.
 *
 * <p>Module: attempt (application service).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Service
class AttemptService {

    record Answer(UUID questionId, Integer selectedIndex) {}

    record ReviewItem(Question question, Integer selectedIndex, boolean correct) {}

    record Review(Attempt attempt, List<ReviewItem> items) {}

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{8,100}");

    private final AttemptRepository attempts;
    private final QuizService quizzes;
    private final TransactionTemplate transactions;

    AttemptService(AttemptRepository attempts, QuizService quizzes, TransactionTemplate transactions) {
        this.attempts = attempts;
        this.quizzes = quizzes;
        this.transactions = transactions;
    }

    /**
     * Scores and stores an attempt. Repeating a request with the same idempotency key returns the first result, even if
     * the second request carries different answers, so answers cannot be changed after they were revealed.
     *
     * @throws ApiException 400 invalid key or answers, 404 unknown quiz, 409 quiz not ready or key used for another
     *     quiz
     */
    Review submit(String userId, UUID quizId, String idempotencyKey, List<Answer> answers) {
        if (!IDEMPOTENCY_KEY.matcher(idempotencyKey).matches()) {
            throw ApiException.badRequest("Idempotency-Key must be 8-100 letters, digits, '-' or '_'");
        }
        if (quizzes.get(quizId, userId).status() != QuizStatus.READY) {
            throw ApiException.conflict("The quiz is not ready yet");
        }
        var questions = quizzes.questions(quizId);
        var result = Scorer.score(questions, selections(questions, answers));

        var attemptId = UUID.randomUUID();
        transactions.executeWithoutResult(tx -> {
            if (attempts.insert(attemptId, quizId, userId, result.score(), questions.size(), idempotencyKey)) {
                attempts.insertAnswers(attemptId, result.answers());
            }
        });
        var stored = attempts.findByKey(userId, idempotencyKey)
                .orElseThrow(() -> new IllegalStateException("Attempt was not stored"));
        if (!stored.quizId().equals(quizId)) {
            throw ApiException.conflict("This Idempotency-Key was already used for another quiz");
        }
        return review(stored);
    }

    Review get(String userId, UUID attemptId) {
        return review(attempts.findOwned(attemptId, userId).orElseThrow(() -> ApiException.notFound("Attempt")));
    }

    PageResponse<Attempt> list(String userId, int page, int size) {
        long offset = PageResponse.offset(page, size);
        return new PageResponse<>(attempts.list(userId, size, offset), page, size, attempts.count(userId));
    }

    private static Map<UUID, Integer> selections(List<Question> questions, List<Answer> answers) {
        var known = questions.stream().map(Question::id).collect(Collectors.toSet());
        var selected = new HashMap<UUID, Integer>();
        for (var answer : answers) {
            if (!known.remove(answer.questionId())) {
                throw ApiException.badRequest("Answers must refer to distinct questions of this quiz");
            }
            if (answer.selectedIndex() != null) {
                selected.put(answer.questionId(), answer.selectedIndex());
            }
        }
        return selected;
    }

    private Review review(Attempt attempt) {
        var graded = attempts.answers(attempt.id());
        var items = quizzes.questions(attempt.quizId()).stream()
                .map(question -> {
                    var answer = graded.get(question.id());
                    return answer == null
                            ? new ReviewItem(question, null, false)
                            : new ReviewItem(question, answer.selectedIndex(), answer.correct());
                })
                .toList();
        return new Review(attempt, items);
    }
}
