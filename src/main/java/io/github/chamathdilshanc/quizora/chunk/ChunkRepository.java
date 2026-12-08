package io.github.chamathdilshanc.quizora.chunk;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Chunk access. Every query is limited to one document; callers must have checked that the user owns it.
 *
 * <p>Module: chunk (persistence).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Repository
public class ChunkRepository {

    public record Chunk(UUID id, int index, String content) {}

    public record NewChunk(String content, float[] embedding) {}

    private static final RowMapper<Chunk> MAPPER =
            (rs, row) -> new Chunk(rs.getObject("id", UUID.class), rs.getInt("chunk_index"), rs.getString("content"));

    private final JdbcClient jdbc;
    private final JdbcTemplate template;

    ChunkRepository(JdbcClient jdbc, JdbcTemplate template) {
        this.jdbc = jdbc;
        this.template = template;
    }

    /** Replaces all chunks of a document. Must run inside the caller's transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void replace(UUID documentId, List<NewChunk> chunks) {
        jdbc.sql("DELETE FROM chunks WHERE document_id = ?").param(documentId).update();
        var rows = new ArrayList<Object[]>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            var chunk = chunks.get(i);
            rows.add(
                    new Object[] {UUID.randomUUID(), documentId, i, chunk.content(), vectorLiteral(chunk.embedding())});
        }
        template.batchUpdate(
                "INSERT INTO chunks (id, document_id, chunk_index, content, embedding) VALUES (?, ?, ?, ?, ?::vector)",
                rows);
    }

    /** The chunks closest to {@code query} by cosine distance, nearest first. */
    public List<Chunk> nearest(UUID documentId, float[] query, int limit) {
        return jdbc.sql("""
                        SELECT id, chunk_index, content FROM chunks
                        WHERE document_id = ?
                        ORDER BY embedding <=> ?::vector
                        LIMIT ?
                        """)
                .params(documentId, vectorLiteral(query), limit)
                .query(MAPPER)
                .list();
    }

    /** All chunk IDs of a document in reading order. */
    public List<UUID> idsInOrder(UUID documentId) {
        return jdbc.sql("SELECT id FROM chunks WHERE document_id = ? ORDER BY chunk_index")
                .param(documentId)
                .query(UUID.class)
                .list();
    }

    public List<Chunk> byIds(UUID documentId, List<UUID> ids) {
        return jdbc.sql("""
                        SELECT id, chunk_index, content FROM chunks
                        WHERE document_id = :documentId AND id IN (:ids)
                        ORDER BY chunk_index
                        """)
                .param("documentId", documentId)
                .param("ids", ids)
                .query(MAPPER)
                .list();
    }

    private static String vectorLiteral(float[] vector) {
        var literal = new StringBuilder(vector.length * 12).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                literal.append(',');
            }
            literal.append(vector[i]);
        }
        return literal.append(']').toString();
    }
}
