package io.github.chamathdilshanc.quizora.ai;

import java.util.List;

/**
 * Produces embeddings for document chunks and topic queries.
 *
 * <p>Module: ai.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public interface EmbeddingClient {

    /** Width of the {@code chunks.embedding} column. Changing it requires a migration and re-embedding. */
    int DIMENSIONS = 1024;

    /**
     * Embeds texts.
     *
     * @param texts non-blank inputs
     * @return one vector of {@value #DIMENSIONS} values per input, in the same order
     */
    List<float[]> embed(List<String> texts);
}
