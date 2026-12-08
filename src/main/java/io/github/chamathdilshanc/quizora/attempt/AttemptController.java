package io.github.chamathdilshanc.quizora.attempt;

import io.github.chamathdilshanc.quizora.common.PageResponse;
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
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for attempts. Answers are revealed only through a stored attempt.
 *
 * <p>Module: attempt (transport).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@RestController
@RequestMapping("/api/v1")
class AttemptController {

    record AnswerRequest(
            @NotNull UUID questionId, @Min(0) @Max(3) Integer selectedIndex) {}

    record SubmitRequest(@NotNull @Size(max = 20) List<@NotNull @Valid AnswerRequest> answers) {}

    record AttemptSummary(
            UUID id,
            UUID quizId,
            UUID documentId,
            String documentTitle,
            String topic,
            int score,
            int total,
            Instant submittedAt) {

        static AttemptSummary of(Attempt a) {
            return new AttemptSummary(
                    a.id(),
                    a.quizId(),
                    a.documentId(),
                    a.documentTitle(),
                    a.topic(),
                    a.score(),
                    a.total(),
                    a.submittedAt());
        }
    }

    record ReviewedQuestion(
            UUID questionId,
            int position,
            String text,
            List<String> options,
            Integer selectedIndex,
            int correctIndex,
            boolean correct,
            String explanation,
            String sourcePassage) {

        static ReviewedQuestion of(AttemptService.ReviewItem item) {
            var q = item.question();
            return new ReviewedQuestion(
                    q.id(),
                    q.position(),
                    q.text(),
                    q.options(),
                    item.selectedIndex(),
                    q.correctIndex(),
                    item.correct(),
                    q.explanation(),
                    q.sourcePassage());
        }
    }

    record AttemptReview(AttemptSummary attempt, List<ReviewedQuestion> questions) {

        static AttemptReview of(AttemptService.Review review) {
            return new AttemptReview(
                    AttemptSummary.of(review.attempt()),
                    review.items().stream().map(ReviewedQuestion::of).toList());
        }
    }

    private final AttemptService attempts;

    AttemptController(AttemptService attempts) {
        this.attempts = attempts;
    }

    @PostMapping("/quizzes/{quizId}/attempts")
    @ResponseStatus(HttpStatus.CREATED)
    AttemptReview submit(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable UUID quizId,
            @RequestHeader("Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody SubmitRequest request) {
        var answers = request.answers().stream()
                .map(a -> new AttemptService.Answer(a.questionId(), a.selectedIndex()))
                .toList();
        return AttemptReview.of(attempts.submit(jwt.getSubject(), quizId, idempotencyKey, answers));
    }

    @GetMapping("/attempts")
    PageResponse<AttemptSummary> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = attempts.list(jwt.getSubject(), page, size);
        return new PageResponse<>(
                result.items().stream().map(AttemptSummary::of).toList(), page, size, result.total());
    }

    @GetMapping("/attempts/{id}")
    AttemptReview get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return AttemptReview.of(attempts.get(jwt.getSubject(), id));
    }
}
