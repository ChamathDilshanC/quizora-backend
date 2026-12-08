package io.github.chamathdilshanc.quizora.common;

import org.springframework.http.HttpStatus;

/**
 * An expected failure with a client-safe message. Anything that is not an {@code ApiException} is reported to clients
 * as a generic 500 so internal details never leak.
 *
 * <p>Module: common.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final Long retryAfterSeconds;

    private ApiException(HttpStatus status, String detail, Long retryAfterSeconds, Throwable cause) {
        super(detail, cause);
        this.status = status;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public static ApiException badRequest(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, detail, null, null);
    }

    /** Also used for resources owned by another user, so their existence is not revealed. */
    public static ApiException notFound(String resource) {
        return new ApiException(HttpStatus.NOT_FOUND, resource + " not found", null, null);
    }

    public static ApiException conflict(String detail) {
        return new ApiException(HttpStatus.CONFLICT, detail, null, null);
    }

    public static ApiException tooManyRequests(String detail, long retryAfterSeconds) {
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, detail, retryAfterSeconds, null);
    }

    public static ApiException unavailable(String detail, Throwable cause) {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, detail, null, cause);
    }

    public HttpStatus status() {
        return status;
    }

    public Long retryAfterSeconds() {
        return retryAfterSeconds;
    }
}
