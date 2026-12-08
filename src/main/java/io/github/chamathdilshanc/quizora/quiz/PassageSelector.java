package io.github.chamathdilshanc.quizora.quiz;

import io.github.chamathdilshanc.quizora.ai.EmbeddingClient;
import io.github.chamathdilshanc.quizora.chunk.ChunkRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.stereotype.Component;

/**
 * With a topic, the passages most similar to it. Without one, passages spread across the whole document with a random
 * offset, so repeated quizzes cover different parts. At most {@value #MAX_PASSAGES} passages bound the prompt cost.
 *
 * <p>Module: quiz (domain service).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
class PassageSelector {

    static final int MAX_PASSAGES = 12;
    private static final int MIN_PASSAGES = 4;

    private final ChunkRepository chunks;
    private final EmbeddingClient embeddings;

    PassageSelector(ChunkRepository chunks, EmbeddingClient embeddings) {
        this.chunks = chunks;
        this.embeddings = embeddings;
    }

    List<ChunkRepository.Chunk> select(UUID documentId, String topic, int questionCount) {
        int wanted = Math.clamp(questionCount, MIN_PASSAGES, MAX_PASSAGES);
        if (topic != null) {
            var query = embeddings.embed(List.of(topic)).getFirst();
            return chunks.nearest(documentId, query, wanted);
        }
        var ids = chunks.idsInOrder(documentId);
        if (ids.isEmpty()) {
            return List.of();
        }
        return chunks.byIds(
                documentId, spread(ids, wanted, ThreadLocalRandom.current().nextDouble()));
    }

    /** One ID from each of {@code wanted} equal slices of the list. {@code offset} is in [0, 1). */
    static List<UUID> spread(List<UUID> ids, int wanted, double offset) {
        if (ids.size() <= wanted) {
            return ids;
        }
        double step = (double) ids.size() / wanted;
        var picked = new ArrayList<UUID>(wanted);
        for (int i = 0; i < wanted; i++) {
            picked.add(ids.get(Math.min(ids.size() - 1, (int) ((i + offset) * step))));
        }
        return picked;
    }
}
