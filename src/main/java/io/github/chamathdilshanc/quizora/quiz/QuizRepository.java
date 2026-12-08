package io.github.chamathdilshanc.quizora.quiz;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * SQL for quizzes and questions.
 *
 * <p>Module: quiz (persistence).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Repository
class QuizRepository {

    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

    private static final RowMapper<Quiz> QUIZ = (rs, row) -> new Quiz(
            rs.getObject("id", UUID.class),
            rs.getString("user_id"),
            rs.getObject("document_id", UUID.class),
            rs.getString("topic"),
            Difficulty.valueOf(rs.getString("difficulty")),
            rs.getInt("requested_count"),
            rs.getInt("question_count"),
            QuizStatus.valueOf(rs.getString("status")),
            rs.getString("failure_reason"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;
    private final JdbcTemplate template;
    private final JsonMapper json;

    QuizRepository(JdbcClient jdbc, JdbcTemplate template, JsonMapper json) {
        this.jdbc = jdbc;
        this.template = template;
        this.json = json;
    }

    void insert(UUID id, String userId, UUID documentId, String topic, Difficulty difficulty, int requestedCount) {
        jdbc.sql("""
                        INSERT INTO quizzes (id, user_id, document_id, topic, difficulty, requested_count, status)
                        VALUES (?, ?, ?, ?, ?, ?, 'GENERATING')
                        """)
                .params(id, userId, documentId, topic, difficulty.name(), requestedCount)
                .update();
    }

    Optional<Quiz> findById(UUID id) {
        return jdbc.sql("SELECT * FROM quizzes WHERE id = ?")
                .param(id)
                .query(QUIZ)
                .optional();
    }

    Optional<Quiz> findOwned(UUID id, String userId) {
        return jdbc.sql("SELECT * FROM quizzes WHERE id = ? AND user_id = ?")
                .params(id, userId)
                .query(QUIZ)
                .optional();
    }

    Optional<Quiz> lock(UUID id) {
        return jdbc.sql("SELECT * FROM quizzes WHERE id = ? FOR UPDATE")
                .param(id)
                .query(QUIZ)
                .optional();
    }

    /** @param documentId optional filter, may be {@code null} */
    List<Quiz> list(String userId, UUID documentId, int limit, long offset) {
        return jdbc.sql("""
                        SELECT * FROM quizzes
                        WHERE user_id = :userId AND (CAST(:documentId AS uuid) IS NULL OR document_id = :documentId)
                        ORDER BY created_at DESC, id
                        LIMIT :limit OFFSET :offset
                        """)
                .param("userId", userId)
                .param("documentId", documentId)
                .param("limit", limit)
                .param("offset", offset)
                .query(QUIZ)
                .list();
    }

    long count(String userId, UUID documentId) {
        return jdbc.sql("""
                        SELECT count(*) FROM quizzes
                        WHERE user_id = :userId AND (CAST(:documentId AS uuid) IS NULL OR document_id = :documentId)
                        """)
                .param("userId", userId)
                .param("documentId", documentId)
                .query(Long.class)
                .single();
    }

    boolean transition(UUID id, QuizStatus to, String failureReason, QuizStatus from) {
        return jdbc.sql("""
                                UPDATE quizzes SET status = ?, failure_reason = ?, updated_at = now()
                                WHERE id = ? AND status = ?
                                """).params(to.name(), failureReason, id, from.name()).update() == 1;
    }

    void markReady(UUID id, int questionCount) {
        jdbc.sql("UPDATE quizzes SET status = 'READY', question_count = ?, failure_reason = NULL, updated_at = now()"
                        + " WHERE id = ?")
                .params(questionCount, id)
                .update();
    }

    int failStale(Instant cutoff, String reason) {
        return jdbc.sql("""
                        UPDATE quizzes SET status = 'FAILED', failure_reason = ?, updated_at = now()
                        WHERE status = 'GENERATING' AND updated_at < ?
                        """)
                .params(reason, OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC))
                .update();
    }

    void insertQuestions(UUID quizId, List<Question> questions) {
        var rows = new ArrayList<Object[]>(questions.size());
        for (var q : questions) {
            rows.add(new Object[] {
                q.id(),
                quizId,
                q.position(),
                q.text(),
                json.writeValueAsString(q.options()),
                q.correctIndex(),
                q.explanation(),
                q.sourceChunkId()
            });
        }
        template.batchUpdate("""
                INSERT INTO questions
                    (id, quiz_id, position, text, options, correct_index, explanation, source_chunk_id)
                VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?)
                """, rows);
    }

    List<Question> questions(UUID quizId) {
        return jdbc.sql("""
                        SELECT q.*, c.content AS source_passage
                        FROM questions q LEFT JOIN chunks c ON c.id = q.source_chunk_id
                        WHERE q.quiz_id = ?
                        ORDER BY q.position
                        """)
                .param(quizId)
                .query((rs, row) -> new Question(
                        rs.getObject("id", UUID.class),
                        rs.getInt("position"),
                        rs.getString("text"),
                        json.readValue(rs.getString("options"), STRINGS),
                        rs.getInt("correct_index"),
                        rs.getString("explanation"),
                        rs.getObject("source_chunk_id", UUID.class),
                        rs.getString("source_passage")))
                .list();
    }
}
