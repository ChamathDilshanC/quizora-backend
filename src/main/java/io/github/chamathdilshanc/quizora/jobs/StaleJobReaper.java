package io.github.chamathdilshanc.quizora.jobs;

import io.github.chamathdilshanc.quizora.common.QuizoraProperties;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Safety net for a message lost between the database write and SQS, or a worker killed mid-job. Users then see a
 * failed state with a retry action instead of a spinner that never ends.
 *
 * <p>Module: jobs.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
@ConditionalOnProperty(name = "quizora.worker.enabled", havingValue = "true")
class StaleJobReaper {

    private static final Logger log = LoggerFactory.getLogger(StaleJobReaper.class);

    private final List<JobHandler> handlers;
    private final QuizoraProperties properties;

    StaleJobReaper(List<JobHandler> handlers, QuizoraProperties properties) {
        this.handlers = handlers;
        this.properties = properties;
    }

    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT5M")
    void reap() {
        var cutoff = Instant.now().minus(properties.worker().staleAfter());
        for (var handler : handlers) {
            int failed = handler.failStale(cutoff);
            if (failed > 0) {
                log.warn("marked {} stale {} job(s) as failed", failed, handler.type());
            }
        }
    }
}
