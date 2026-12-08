package io.github.chamathdilshanc.quizora.jobs;

/**
 * The message is user-facing: it explains why the work can never succeed as submitted.
 *
 * <p>Module: jobs.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public class PermanentJobException extends RuntimeException {

    public PermanentJobException(String userMessage) {
        super(userMessage);
    }

    public PermanentJobException(String userMessage, Throwable cause) {
        super(userMessage, cause);
    }
}
