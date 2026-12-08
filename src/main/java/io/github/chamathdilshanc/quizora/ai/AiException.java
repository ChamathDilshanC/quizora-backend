package io.github.chamathdilshanc.quizora.ai;

/**
 * Signals a failed AI call and whether trying again later could succeed.
 *
 * <p>Module: ai.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public class AiException extends RuntimeException {

    private final boolean retryable;

    public AiException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
