package io.github.chamathdilshanc.quizora.document;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * SQL for the documents table.
 *
 * <p>Module: document (persistence).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Repository
class DocumentRepository {

    private static final RowMapper<Document> MAPPER = (rs, row) -> new Document(
            rs.getObject("id", UUID.class),
            rs.getString("user_id"),
            rs.getString("title"),
            rs.getString("s3_key"),
            rs.getString("content_type"),
            rs.getLong("size_bytes"),
            DocumentStatus.valueOf(rs.getString("status")),
            rs.getString("failure_reason"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;

    DocumentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return false when a document with the same S3 key already exists */
    boolean insert(UUID id, String userId, String title, String s3Key, String contentType, long sizeBytes) {
        return jdbc.sql("""
                                INSERT INTO documents (id, user_id, title, s3_key, content_type, size_bytes, status)
                                VALUES (?, ?, ?, ?, ?, ?, 'UPLOADED')
                                ON CONFLICT (s3_key) DO NOTHING
                                """)
                        .params(id, userId, title, s3Key, contentType, sizeBytes)
                        .update()
                == 1;
    }

    Optional<Document> findById(UUID id) {
        return jdbc.sql("SELECT * FROM documents WHERE id = ?")
                .param(id)
                .query(MAPPER)
                .optional();
    }

    Optional<Document> findOwned(UUID id, String userId) {
        return jdbc.sql("SELECT * FROM documents WHERE id = ? AND user_id = ?")
                .params(id, userId)
                .query(MAPPER)
                .optional();
    }

    Optional<Document> findByKey(String s3Key, String userId) {
        return jdbc.sql("SELECT * FROM documents WHERE s3_key = ? AND user_id = ?")
                .params(s3Key, userId)
                .query(MAPPER)
                .optional();
    }

    List<Document> list(String userId, int limit, long offset) {
        return jdbc.sql("SELECT * FROM documents WHERE user_id = ? ORDER BY created_at DESC, id LIMIT ? OFFSET ?")
                .params(userId, limit, offset)
                .query(MAPPER)
                .list();
    }

    long count(String userId) {
        return jdbc.sql("SELECT count(*) FROM documents WHERE user_id = ?")
                .param(userId)
                .query(Long.class)
                .single();
    }

    /** Row lock for the rest of the transaction, so concurrent deliveries of one job serialise. */
    Optional<Document> lock(UUID id) {
        return jdbc.sql("SELECT * FROM documents WHERE id = ? FOR UPDATE")
                .param(id)
                .query(MAPPER)
                .optional();
    }

    /** Moves to {@code to} only from one of the {@code from} states. */
    boolean transition(UUID id, DocumentStatus to, String failureReason, DocumentStatus... from) {
        return jdbc.sql("""
                                UPDATE documents SET status = :to, failure_reason = :reason, updated_at = now()
                                WHERE id = :id AND status IN (:from)
                                """)
                        .param("to", to.name())
                        .param("reason", failureReason)
                        .param("id", id)
                        .param("from", List.of(from).stream().map(Enum::name).toList())
                        .update()
                == 1;
    }

    int failStale(Instant cutoff, String reason) {
        return jdbc.sql("""
                        UPDATE documents SET status = 'FAILED', failure_reason = ?, updated_at = now()
                        WHERE status IN ('UPLOADED', 'PROCESSING') AND updated_at < ?
                        """)
                .params(reason, OffsetDateTime.ofInstant(cutoff, ZoneOffset.UTC))
                .update();
    }
}
