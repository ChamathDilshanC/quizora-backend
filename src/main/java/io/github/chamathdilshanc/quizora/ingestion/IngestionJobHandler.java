package io.github.chamathdilshanc.quizora.ingestion;

import io.github.chamathdilshanc.quizora.ai.AiException;
import io.github.chamathdilshanc.quizora.ai.EmbeddingClient;
import io.github.chamathdilshanc.quizora.chunk.ChunkRepository;
import io.github.chamathdilshanc.quizora.document.DocumentService;
import io.github.chamathdilshanc.quizora.document.DocumentStatus;
import io.github.chamathdilshanc.quizora.jobs.JobHandler;
import io.github.chamathdilshanc.quizora.jobs.JobProgress;
import io.github.chamathdilshanc.quizora.jobs.JobType;
import io.github.chamathdilshanc.quizora.jobs.PermanentJobException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Background job: extract, chunk, embed and store an uploaded document.
 *
 * <p>Module: ingestion (application service).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
class IngestionJobHandler implements JobHandler {

    private static final Logger log = LoggerFactory.getLogger(IngestionJobHandler.class);
    private static final int EMBED_BATCH = 25;

    private final DocumentService documents;
    private final TextExtractor extractor;
    private final TextChunker chunker;
    private final EmbeddingClient embeddings;
    private final ChunkRepository chunks;
    private final JobProgress progress;

    IngestionJobHandler(
            DocumentService documents,
            TextExtractor extractor,
            TextChunker chunker,
            EmbeddingClient embeddings,
            ChunkRepository chunks,
            JobProgress progress) {
        this.documents = documents;
        this.extractor = extractor;
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.chunks = chunks;
        this.progress = progress;
    }

    @Override
    public JobType type() {
        return JobType.INGEST;
    }

    @Override
    public void handle(UUID documentId) {
        var document = documents.findForProcessing(documentId).orElse(null);
        if (document == null || document.status() == DocumentStatus.READY) {
            return;
        }
        long started = System.nanoTime();
        documents.markProcessing(documentId);

        progress.update(JobType.INGEST, documentId, "Extracting text", 10);
        var text = extractor.extract(documents.download(document), document.contentType());
        var pieces = chunker.split(text);

        var results = new ArrayList<ChunkRepository.NewChunk>(pieces.size());
        try {
            for (int from = 0; from < pieces.size(); from += EMBED_BATCH) {
                progress.update(JobType.INGEST, documentId, "Creating embeddings", 20 + 70 * from / pieces.size());
                var batch = pieces.subList(from, Math.min(from + EMBED_BATCH, pieces.size()));
                var vectors = embeddings.embed(batch);
                for (int i = 0; i < batch.size(); i++) {
                    results.add(new ChunkRepository.NewChunk(batch.get(i), vectors.get(i)));
                }
            }
        } catch (AiException ex) {
            if (ex.retryable()) {
                throw ex;
            }
            throw new PermanentJobException("The document could not be indexed", ex);
        }

        documents.complete(documentId, () -> chunks.replace(documentId, results));
        progress.update(JobType.INGEST, documentId, "Ready", 100);
        log.info(
                "document.ready documentId={} chunks={} durationMs={}",
                documentId,
                results.size(),
                (System.nanoTime() - started) / 1_000_000);
    }

    @Override
    public void fail(UUID documentId, String reason) {
        documents.markFailed(documentId, reason);
    }

    @Override
    public int failStale(Instant cutoff) {
        return documents.failStale(cutoff);
    }
}
