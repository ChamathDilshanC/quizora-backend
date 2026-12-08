package io.github.chamathdilshanc.quizora.document;

import io.github.chamathdilshanc.quizora.common.ApiException;
import io.github.chamathdilshanc.quizora.common.DailyQuota;
import io.github.chamathdilshanc.quizora.common.PageResponse;
import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import io.github.chamathdilshanc.quizora.jobs.JobPublisher;
import io.github.chamathdilshanc.quizora.jobs.JobType;
import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import software.amazon.awssdk.core.exception.SdkException;

/**
 * Methods that take a {@code userId} enforce ownership. The methods without one are for background processing, where
 * the document ID comes from our own queue.
 *
 * <p>Module: document (application service).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Service
public class DocumentService {

    public record UploadTicket(URI uploadUrl, String s3Key, Instant expiresAt) {}

    private static final String QUOTA = "upload";
    private static final String URL_QUOTA = "upload-url";

    private final DocumentRepository documents;
    private final DocumentStorage storage;
    private final UploadPolicy policy;
    private final JobPublisher jobs;
    private final DailyQuota quota;
    private final TransactionTemplate transactions;
    private final int uploadsPerDay;

    DocumentService(
            DocumentRepository documents,
            DocumentStorage storage,
            UploadPolicy policy,
            JobPublisher jobs,
            DailyQuota quota,
            TransactionTemplate transactions,
            QuizoraProperties properties) {
        this.documents = documents;
        this.storage = storage;
        this.policy = policy;
        this.jobs = jobs;
        this.quota = quota;
        this.transactions = transactions;
        this.uploadsPerDay = properties.limits().uploadsPerDay();
    }

    public UploadTicket requestUpload(String userId, String fileName, String contentType, long sizeBytes) {
        policy.check(fileName, contentType, sizeBytes);
        // Every URL lets the caller store up to the size limit, registered or not, so URLs are metered too. The factor
        // leaves room for failed or abandoned uploads.
        quota.consume(URL_QUOTA, userId, uploadsPerDay * 2);
        var key = policy.newKey(userId, contentType);
        var presigned = storage.presignUpload(key, contentType, sizeBytes);
        return new UploadTicket(presigned.url(), key, presigned.expiresAt());
    }

    /**
     * Registers an uploaded object and queues it for ingestion. Calling it again with the same key returns the
     * existing document.
     *
     * @throws ApiException 400 if the object is missing or not acceptable, 429 over the daily limit, 503 if the job
     *     could not be queued
     */
    public Document register(String userId, String s3Key, String title) {
        policy.checkOwnKey(userId, s3Key);
        var existing = documents.findByKey(s3Key, userId);
        if (existing.isPresent()) {
            return existing.get();
        }
        var object = storage.stat(s3Key).orElseThrow(() -> ApiException.badRequest("The file has not been uploaded"));
        policy.checkSize(object.sizeBytes());
        if (!policy.isAllowedType(object.contentType())) {
            throw ApiException.badRequest("Uploaded file has an unsupported type");
        }

        quota.consume(QUOTA, userId, uploadsPerDay);
        var id = UUID.randomUUID();
        if (!documents.insert(id, userId, title.strip(), s3Key, object.contentType(), object.sizeBytes())) {
            quota.refund(QUOTA, userId);
            return documents.findByKey(s3Key, userId).orElseThrow(() -> ApiException.notFound("Document"));
        }
        enqueue(id, userId);
        return get(id, userId);
    }

    /** Queues a failed document again. */
    public Document retry(UUID id, String userId) {
        var document = get(id, userId);
        if (document.status() != DocumentStatus.FAILED) {
            throw ApiException.conflict("Only a failed document can be retried");
        }
        quota.consume(QUOTA, userId, uploadsPerDay);
        if (!documents.transition(id, DocumentStatus.UPLOADED, null, DocumentStatus.FAILED)) {
            quota.refund(QUOTA, userId);
            throw ApiException.conflict("The document is already being retried");
        }
        enqueue(id, userId);
        return get(id, userId);
    }

    public Document get(UUID id, String userId) {
        return documents.findOwned(id, userId).orElseThrow(() -> ApiException.notFound("Document"));
    }

    public PageResponse<Document> list(String userId, int page, int size) {
        long offset = PageResponse.offset(page, size);
        List<Document> items = documents.list(userId, size, offset);
        return new PageResponse<>(items, page, size, documents.count(userId));
    }

    public Optional<Document> findForProcessing(UUID id) {
        return documents.findById(id);
    }

    public byte[] download(Document document) {
        return storage.download(document.s3Key());
    }

    public void markProcessing(UUID id) {
        documents.transition(
                id,
                DocumentStatus.PROCESSING,
                null,
                DocumentStatus.UPLOADED,
                DocumentStatus.PROCESSING,
                DocumentStatus.FAILED);
    }

    /**
     * Runs {@code writeResults} and marks the document ready in one transaction, unless another delivery of the same
     * job already finished it.
     */
    public void complete(UUID id, Runnable writeResults) {
        transactions.executeWithoutResult(tx -> {
            var current = documents.lock(id).orElse(null);
            if (current == null || current.status() == DocumentStatus.READY) {
                return;
            }
            writeResults.run();
            documents.transition(id, DocumentStatus.READY, null, current.status());
        });
    }

    public void markFailed(UUID id, String reason) {
        documents.transition(id, DocumentStatus.FAILED, reason, DocumentStatus.UPLOADED, DocumentStatus.PROCESSING);
    }

    public int failStale(Instant cutoff) {
        return documents.failStale(cutoff, "Processing timed out. Please retry.");
    }

    private void enqueue(UUID id, String userId) {
        try {
            jobs.publish(JobType.INGEST, id);
        } catch (SdkException ex) {
            documents.transition(
                    id, DocumentStatus.FAILED, "Could not start processing. Please retry.", DocumentStatus.UPLOADED);
            quota.refund(QUOTA, userId);
            throw ApiException.unavailable("Processing is temporarily unavailable", ex);
        }
    }
}
