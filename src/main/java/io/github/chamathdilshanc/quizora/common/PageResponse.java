package io.github.chamathdilshanc.quizora.common;

import java.util.List;

/**
 * One page of results.
 *
 * <p>Module: common (transport).
 *
 * @param items rows of this page, newest first
 * @param page zero-based page number
 * @param size requested page size
 * @param total number of rows across all pages
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public record PageResponse<T>(List<T> items, int page, int size, long total) {

    public static final int MAX_SIZE = 50;

    /**
     * Validates paging parameters.
     *
     * @return the row offset
     * @throws ApiException 400 if {@code page} is negative or {@code size} is outside 1..{@value #MAX_SIZE}
     */
    public static long offset(int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw ApiException.badRequest("page must be >= 0 and size between 1 and " + MAX_SIZE);
        }
        return (long) page * size;
    }
}
