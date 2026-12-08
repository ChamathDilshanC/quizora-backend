package io.github.chamathdilshanc.quizora.quiz;

import io.github.chamathdilshanc.quizora.common.ApiException;
import io.github.chamathdilshanc.quizora.common.DailyQuota;
import io.github.chamathdilshanc.quizora.common.PageResponse;
import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import io.github.chamathdilshanc.quizora.document.DocumentService;
import io.github.chamathdilshanc.quizora.document.DocumentStatus;
import io.github.chamathdilshanc.quizora.jobs.JobPublisher;
import io.github.chamathdilshanc.quizora.jobs.JobType;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * Every method is scoped to the calling user; another user's quiz or document is reported as not found.
 *
 * <p>Module: quiz (application service).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Service
public class QuizService {

    private static final String QUOTA = "quiz";

    private final QuizRepository quizzes;
    private final DocumentService documents;
    private final JobPublisher jobs;
    private final DailyQuota quota;
    private final int quizzesPerDay;

    QuizService(
            QuizRepository quizzes,
            DocumentService documents,
            JobPublisher jobs,
            DailyQuota quota,
            QuizoraProperties properties) {
        this.quizzes = quizzes;
        this.documents = documents;
        this.jobs = jobs;
        this.quota = quota;
        this.quizzesPerDay = properties.limits().quizzesPerDay();
    }

    /**
     * Queues generation of a new quiz.
     *
     * @param topic optional focus; blank is treated as none
     * @throws ApiException 404 unknown document, 409 document not ready, 429 over the daily limit, 503 if the job
     *     could not be queued
     */
    public Quiz create(String userId, UUID documentId, int questionCount, Difficulty difficulty, String topic) {
        if (documents.get(documentId, userId).status() != DocumentStatus.READY) {
            throw ApiException.conflict("The document is not ready yet");
        }
        var focus = topic == null || topic.isBlank() ? null : topic.strip();
        quota.consume(QUOTA, userId, quizzesPerDay);
        var id = UUID.randomUUID();
        quizzes.insert(id, userId, documentId, focus, difficulty, questionCount);
        enqueue(id, userId);
        return get(id, userId);
    }

    /** Queues a failed quiz again. */
    public Quiz retry(UUID id, String userId) {
        if (get(id, userId).status() != QuizStatus.FAILED) {
            throw ApiException.conflict("Only a failed quiz can be retried");
        }
        quota.consume(QUOTA, userId, quizzesPerDay);
        if (!quizzes.transition(id, QuizStatus.GENERATING, null, QuizStatus.FAILED)) {
            quota.refund(QUOTA, userId);
            throw ApiException.conflict("The quiz is already being retried");
        }
        enqueue(id, userId);
        return get(id, userId);
    }

    public Quiz get(UUID id, String userId) {
        return quizzes.findOwned(id, userId).orElseThrow(() -> ApiException.notFound("Quiz"));
    }

    /** @param documentId optional filter, may be {@code null} */
    public PageResponse<Quiz> list(String userId, UUID documentId, int page, int size) {
        long offset = PageResponse.offset(page, size);
        return new PageResponse<>(
                quizzes.list(userId, documentId, size, offset), page, size, quizzes.count(userId, documentId));
    }

    /**
     * Questions including their answers. The caller must have checked ownership with {@link #get} and must not send
     * answers to the client before the attempt is stored.
     */
    public List<Question> questions(UUID quizId) {
        return quizzes.questions(quizId);
    }

    private void enqueue(UUID id, String userId) {
        try {
            jobs.publish(JobType.GENERATE, id);
        } catch (SdkException ex) {
            quizzes.transition(
                    id, QuizStatus.FAILED, "Could not start generation. Please retry.", QuizStatus.GENERATING);
            quota.refund(QUOTA, userId);
            throw ApiException.unavailable("Quiz generation is temporarily unavailable", ex);
        }
    }
}
