package io.github.chamathdilshanc.quizora.attempt;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL for attempts and their answers.
 *
 * <p>Module: attempt (persistence).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Repository
class AttemptRepository {

    private static final String SELECT = """
            SELECT a.id, a.quiz_id, q.document_id, d.title, q.topic, a.score, a.total, a.submitted_at
            FROM attempts a
            JOIN quizzes q ON q.id = a.quiz_id
            JOIN documents d ON d.id = q.document_id
            """;

    private static final RowMapper<Attempt> MAPPER = (rs, row) -> new Attempt(
            rs.getObject("id", UUID.class),
            rs.getObject("quiz_id", UUID.class),
            rs.getObject("document_id", UUID.class),
            rs.getString("title"),
            rs.getString("topic"),
            rs.getInt("score"),
            rs.getInt("total"),
            rs.getObject("submitted_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    AttemptRepository(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    /** @return false if this user already used the idempotency key */
    boolean insert(UUID id, UUID quizId, String userId, int score, int total, String idempotencyKey) {
        return jdbc.sql("""
                                INSERT INTO attempts (id, quiz_id, user_id, score, total, idempotency_key)
                                VALUES (?, ?, ?, ?, ?, ?)
                                ON CONFLICT (user_id, idempotency_key) DO NOTHING
                                """)
                        .params(id, quizId, userId, score, total, idempotencyKey)
                        .update()
                == 1;
    }

    void insertAnswers(UUID attemptId, List<Scorer.Graded> answers) {
        var rows = new ArrayList<Object[]>(answers.size());
        for (var answer : answers) {
            rows.add(new Object[] {
                UUID.randomUUID(), attemptId, answer.questionId(), answer.selectedIndex(), answer.correct()
            });
        }
        template.batchUpdate(
                "INSERT INTO attempt_answers (id, attempt_id, question_id, selected_index, is_correct)"
                        + " VALUES (?, ?, ?, ?, ?)",
                rows);
    }

    Optional<Attempt> findOwned(UUID id, String userId) {
        return jdbc.sql(SELECT + " WHERE a.id = ? AND a.user_id = ?")
                .params(id, userId)
                .query(MAPPER)
                .optional();
    }

    Optional<Attempt> findByKey(String userId, String idempotencyKey) {
        return jdbc.sql(SELECT + " WHERE a.user_id = ? AND a.idempotency_key = ?")
                .params(userId, idempotencyKey)
                .query(MAPPER)
                .optional();
    }

    List<Attempt> list(String userId, int limit, long offset) {
        return jdbc.sql(SELECT + " WHERE a.user_id = ? ORDER BY a.submitted_at DESC, a.id LIMIT ? OFFSET ?")
                .params(userId, limit, offset)
                .query(MAPPER)
                .list();
    }

    long count(String userId) {
        return jdbc.sql("SELECT count(*) FROM attempts WHERE user_id = ?")
                .param(userId)
                .query(Long.class)
                .single();
    }

    /** Graded answers keyed by question ID. */
    Map<UUID, Scorer.Graded> answers(UUID attemptId) {
        var result = new HashMap<UUID, Scorer.Graded>();
        jdbc.sql("SELECT question_id, selected_index, is_correct FROM attempt_answers WHERE attempt_id = ?")
                .param(attemptId)
                .query((rs, row) -> new Scorer.Graded(
                        rs.getObject("question_id", UUID.class),
                        rs.getObject("selected_index", Integer.class),
                        rs.getBoolean("is_correct")))
                .list()
                .forEach(answer -> result.put(answer.questionId(), answer));
        return result;
    }
}
