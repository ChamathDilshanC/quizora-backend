package io.github.chamathdilshanc.quizora.document;

import io.github.chamathdilshanc.quizora.common.PageResponse;
import io.github.chamathdilshanc.quizora.jobs.JobProgress;
import io.github.chamathdilshanc.quizora.jobs.JobType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for documents.
 *
 * <p>Module: document (transport).
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@RestController
@RequestMapping("/api/v1/documents")
class DocumentController {

    record UploadUrlRequest(
            @NotBlank @Size(max = 255) String fileName,
            @NotBlank String contentType,
            @Positive long sizeBytes) {}

    record UploadUrlResponse(URI uploadUrl, String s3Key, Instant expiresAt) {}

    record CreateDocumentRequest(
            @NotBlank @Size(max = 300) String s3Key,
            @NotBlank @Size(max = 200) String title) {}

    /** The storage key and owner are internal and deliberately absent. */
    record DocumentView(
            UUID id,
            String title,
            String contentType,
            long sizeBytes,
            DocumentStatus status,
            String failureReason,
            Instant createdAt) {

        static DocumentView of(Document d) {
            return new DocumentView(
                    d.id(), d.title(), d.contentType(), d.sizeBytes(), d.status(), d.failureReason(), d.createdAt());
        }
    }

    record StatusView(UUID id, DocumentStatus status, String stage, int percent, String failureReason) {}

    private final DocumentService documents;
    private final JobProgress progress;

    DocumentController(DocumentService documents, JobProgress progress) {
        this.documents = documents;
        this.progress = progress;
    }

    @PostMapping("/upload-url")
    UploadUrlResponse uploadUrl(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UploadUrlRequest request) {
        var ticket = documents.requestUpload(
                jwt.getSubject(), request.fileName(), request.contentType(), request.sizeBytes());
        return new UploadUrlResponse(ticket.uploadUrl(), ticket.s3Key(), ticket.expiresAt());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    DocumentView create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody CreateDocumentRequest request) {
        return DocumentView.of(documents.register(jwt.getSubject(), request.s3Key(), request.title()));
    }

    @GetMapping
    PageResponse<DocumentView> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        var result = documents.list(jwt.getSubject(), page, size);
        return new PageResponse<>(result.items().stream().map(DocumentView::of).toList(), page, size, result.total());
    }

    @GetMapping("/{id}")
    DocumentView get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return DocumentView.of(documents.get(id, jwt.getSubject()));
    }

    @GetMapping("/{id}/status")
    StatusView status(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        var document = documents.get(id, jwt.getSubject());
        var current = progress.read(JobType.INGEST, id)
                .filter(p -> document.status() == DocumentStatus.PROCESSING)
                .orElse(new JobProgress.Progress(
                        document.status().name(), document.status() == DocumentStatus.READY ? 100 : 0));
        return new StatusView(id, document.status(), current.stage(), current.percent(), document.failureReason());
    }

    @PostMapping("/{id}/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    DocumentView retry(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return DocumentView.of(documents.retry(id, jwt.getSubject()));
    }
}
