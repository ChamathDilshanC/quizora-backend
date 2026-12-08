package io.github.chamathdilshanc.quizora.jobs;

import java.time.Instant;
import java.util.UUID;

/**
 * Runs one kind of job. Delivery is at-least-once, so {@link #handle} must be idempotent and tolerate two workers
 * running the same ID concurrently.
 *
 * <p>Module: jobs.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public interface JobHandler {

    JobType type();

    /**
     * Does the work for one entity.
     *
     * @throws PermanentJobException if retrying cannot help
     * @throws RuntimeException for transient failures; the message is redelivered
     */
    void handle(UUID id);

    /** Records that the work failed for good. {@code reason} is shown to the user. */
    void fail(UUID id, String reason);

    /** Fails entities still unfinished since before {@code cutoff}, e.g. because a message was lost. */
    int failStale(Instant cutoff);
}
