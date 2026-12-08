package io.github.chamathdilshanc.quizora.jobs;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Progress is a convenience: the database status is authoritative, so Redis errors are logged and ignored.
 *
 * <p>Module: jobs.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
public class JobProgress {

    public record Progress(String stage, int percent) {}

    private static final Logger log = LoggerFactory.getLogger(JobProgress.class);
    private static final Duration TTL = Duration.ofHours(1);

    private final StringRedisTemplate redis;

    JobProgress(StringRedisTemplate redis) {
        this.redis = redis;
    }

    public void update(JobType type, UUID id, String stage, int percent) {
        try {
            redis.opsForValue().set(key(type, id), percent + ":" + stage, TTL);
        } catch (DataAccessException ex) {
            log.warn("could not record progress: {}", ex.getMessage());
        }
    }

    public Optional<Progress> read(JobType type, UUID id) {
        try {
            return Optional.ofNullable(redis.opsForValue().get(key(type, id))).map(value -> {
                var parts = value.split(":", 2);
                return new Progress(parts[1], Integer.parseInt(parts[0]));
            });
        } catch (DataAccessException ex) {
            log.warn("could not read progress: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private static String key(JobType type, UUID id) {
        return "job:" + type + ":" + id;
    }
}
