package io.github.chamathdilshanc.quizora.quiz;

import io.github.chamathdilshanc.quizora.common.PageResponse;
import io.github.chamathdilshanc.quizora.jobs.JobProgress;
import io.github.chamathdilshanc.quizora.jobs.JobType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for quizzes. Never exposes answers.
 *
 * <p>Module: quiz (transport).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@RestController
@RequestMapping("/api/v1/quizzes")
class QuizController {

    record CreateQuizRequest(
            @NotNull UUID documentId,
            @Min(1) @Max(20) int questionCount,
            @NotNull Difficulty difficulty,
            @Size(max = 200) String topic) {}

    record QuizSummary(
            UUID id,
            UUID documentId,
            String topic,
            Difficulty difficulty,
            int requestedCount,
            int questionCount,
            QuizStatus status,
            String failureReason,
            Instant createdAt) {

        static QuizSummary of(Quiz q) {
            return new QuizSummary(
                    q.id(),
                    q.documentId(),
                    q.topic(),
                    q.difficulty(),
                    q.requestedCount(),
                    q.questionCount(),
                    q.status(),
                    q.failureReason(),
                    q.createdAt());
        }
    }

    /** Deliberately has no field that could carry the answer, the explanation or the source passage. */
    record QuestionView(UUID id, int position, String text, List<String> options) {

        static QuestionView of(Question q) {
            return new QuestionView(q.id(), q.position(), q.text(), q.options());
        }
    }

    record QuizDetail(QuizSummary quiz, String stage, int percent, List<QuestionView> questions) {}

    private final QuizService quizzes;
    private final JobProgress progress;

    QuizController(QuizService quizzes, JobProgress progress) {
        this.quizzes = quizzes;
        this.progress = progress;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    QuizSummary create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateQuizRequest request) {
        return QuizSummary.of(quizzes.create(
                jwt.getSubject(),
                request.documentId(),
                request.questionCount(),
                request.difficulty(),
                request.topic()));
    }

    @GetMapping
    PageResponse<QuizSummary> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) UUID documentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = quizzes.list(jwt.getSubject(), documentId, page, size);
        return new PageResponse<>(result.items().stream().map(QuizSummary::of).toList(), page, size, result.total());
    }

    @GetMapping("/{id}")
    QuizDetail get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        var quiz = quizzes.get(id, jwt.getSubject());
        var current = progress.read(JobType.GENERATE, id)
                .filter(p -> quiz.status() == QuizStatus.GENERATING)
                .orElse(new JobProgress.Progress(quiz.status().name(), quiz.status() == QuizStatus.READY ? 100 : 0));
        List<QuestionView> questions = quiz.status() == QuizStatus.READY
                ? quizzes.questions(id).stream().map(QuestionView::of).toList()
                : List.of();
        return new QuizDetail(QuizSummary.of(quiz), current.stage(), current.percent(), questions);
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    QuizSummary retry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return QuizSummary.of(quizzes.retry(id, jwt.getSubject()));
    }
}
