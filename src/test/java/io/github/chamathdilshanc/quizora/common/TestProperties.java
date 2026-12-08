package io.github.chamathdilshanc.quizora.common;

import java.time.Duration;
import java.util.List;

/**
 * Settings for unit tests.
 *
 * <p>Module: test support.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
public final class TestProperties {

    private TestProperties() {}

    public static QuizoraProperties create() {
        return create(100_000);
    }

    public static QuizoraProperties create(int maxExtractedChars) {
        return new QuizoraProperties(
                new QuizoraProperties.Worker(true, 2, Duration.ZERO, Duration.ofSeconds(30), 3, Duration.ofMinutes(30)),
                new QuizoraProperties.Security("http://issuer.test", "client", List.of("http://localhost:3000")),
                new QuizoraProperties.Aws("ap-south-1", "", "", ""),
                new QuizoraProperties.Storage("bucket", Duration.ofMinutes(10)),
                new QuizoraProperties.Queues("http://queue.test/ingest", "http://queue.test/generate"),
                new QuizoraProperties.Limits(1_000_000, 20, 10, maxExtractedChars, Duration.ofSeconds(30)),
                new QuizoraProperties.Ai("stub", "model", "medium", 16_000, "embedding", 2));
    }
}
