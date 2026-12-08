package io.github.chamathdilshanc.quizora.quiz;

import io.github.chamathdilshanc.quizora.ai.AiException;
import io.github.chamathdilshanc.quizora.ai.QuestionGenerator;
import io.github.chamathdilshanc.quizora.ai.QuestionGenerator.Candidate;
import io.github.chamathdilshanc.quizora.chunk.ChunkRepository;
import io.github.chamathdilshanc.quizora.jobs.JobHandler;
import io.github.chamathdilshanc.quizora.jobs.JobProgress;
import io.github.chamathdilshanc.quizora.jobs.JobType;
import io.github.chamathdilshanc.quizora.jobs.PermanentJobException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.IntStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Background job: generate, validate and store the questions of a quiz.
 *
 * <p>Module: quiz (application service).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
class QuizGenerationJobHandler implements JobHandler {

    private static final Logger log = LoggerFactory.getLogger(QuizGenerationJobHandler.class);

    private final QuizRepository quizzes;
    private final PassageSelector passages;
    private final QuestionGenerator generator;
    private final McqValidator validator;
    private final TransactionTemplate transactions;
    private final JobProgress progress;

    QuizGenerationJobHandler(
            QuizRepository quizzes,
            PassageSelector passages,
            QuestionGenerator generator,
            McqValidator validator,
            TransactionTemplate transactions,
            JobProgress progress) {
        this.quizzes = quizzes;
        this.passages = passages;
        this.generator = generator;
        this.validator = validator;
        this.transactions = transactions;
        this.progress = progress;
    }

    @Override
    public JobType type() {
        return JobType.GENERATE;
    }

    @Override
    public void handle(UUID quizId) {
        var quiz = quizzes.findById(quizId).orElse(null);
        if (quiz == null || quiz.status() != QuizStatus.GENERATING) {
            return;
        }
        long started = System.nanoTime();
        try {
            progress.update(JobType.GENERATE, quizId, "Selecting passages", 10);
            var selected = passages.select(quiz.documentId(), quiz.topic(), quiz.requestedCount());
            if (selected.isEmpty()) {
                throw new PermanentJobException("The document has no readable content");
            }
            progress.update(JobType.GENERATE, quizId, "Writing questions", 30);
            var questions = generate(quiz, selected);
            store(quizId, questions);
            progress.update(JobType.GENERATE, quizId, "Ready", 100);
            log.info(
                    "quiz.ready quizId={} requested={} generated={} durationMs={}",
                    quizId,
                    quiz.requestedCount(),
                    questions.size(),
                    (System.nanoTime() - started) / 1_000_000);
        } catch (AiException ex) {
            if (ex.retryable()) {
                throw ex;
            }
            throw new PermanentJobException("Questions could not be generated from this document", ex);
        }
    }

    @Override
    public void fail(UUID quizId, String reason) {
        quizzes.transition(quizId, QuizStatus.FAILED, reason, QuizStatus.GENERATING);
    }

    @Override
    public int failStale(Instant cutoff) {
        return quizzes.failStale(cutoff, "Generation timed out. Please retry.");
    }

    /** One call, plus one top-up call if validation left fewer questions than requested. */
    private List<Question> generate(Quiz quiz, List<ChunkRepository.Chunk> selected) {
        var texts = selected.stream().map(ChunkRepository.Chunk::content).toList();
        var seen = new HashSet<String>();
        var accepted = new ArrayList<Candidate>(request(quiz, texts, quiz.requestedCount(), List.of(), seen));

        int missing = quiz.requestedCount() - accepted.size();
        if (missing > 0 && !accepted.isEmpty()) {
            progress.update(JobType.GENERATE, quiz.id(), "Writing questions", 70);
            try {
                var asked = accepted.stream().map(Candidate::question).toList();
                accepted.addAll(request(quiz, texts, missing, asked, seen));
            } catch (AiException ex) {
                // A shorter quiz is better than paying for the first call again.
                log.warn("quiz.topup.failed quizId={} retryable={}", quiz.id(), ex.retryable());
            }
        }
        if (accepted.isEmpty()) {
            throw new PermanentJobException(
                    quiz.topic() == null
                            ? "The document does not contain enough material for questions"
                            : "The document does not seem to cover this topic");
        }

        var questions = new ArrayList<Question>();
        for (var candidate : accepted.subList(0, Math.min(accepted.size(), quiz.requestedCount()))) {
            questions.add(toQuestion(candidate, questions.size(), selected));
        }
        return questions;
    }

    private List<Candidate> request(
            Quiz quiz, List<String> texts, int count, List<String> asked, HashSet<String> seen) {
        var request =
                new QuestionGenerator.Request(texts, count, quiz.difficulty().name(), quiz.topic(), asked);
        return validator.accept(generator.generate(request), texts.size(), seen);
    }

    /** Shuffles the options, because models tend to put the correct answer in the same position. */
    private static Question toQuestion(Candidate candidate, int position, List<ChunkRepository.Chunk> selected) {
        var order = new ArrayList<>(
                IntStream.range(0, McqValidator.OPTION_COUNT).boxed().toList());
        Collections.shuffle(order, ThreadLocalRandom.current());
        var source = selected.get(candidate.sourcePassage() - 1);
        return new Question(
                UUID.randomUUID(),
                position,
                candidate.question(),
                order.stream().map(candidate.options()::get).toList(),
                order.indexOf(candidate.correctIndex()),
                candidate.explanation(),
                source.id(),
                source.content());
    }

    private void store(UUID quizId, List<Question> questions) {
        transactions.executeWithoutResult(tx -> {
            var current = quizzes.lock(quizId).orElse(null);
            if (current == null || current.status() != QuizStatus.GENERATING) {
                return;
            }
            quizzes.insertQuestions(quizId, questions);
            quizzes.markReady(quizId, questions.size());
        });
    }
}
