package io.github.chamathdilshanc.quizora.common;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * Counts operations per user per UTC day in Redis. Fails closed: if Redis is unreachable the operation is refused,
 * because every counted operation spends money on AI calls.
 *
 * <p>Module: common.
 *
 * @author ChamathDilshanC
 * @since 2026-12-09 (created)
 * Last modified: 2026-12-09
 */
@Component
public class DailyQuota {

    private final StringRedisTemplate redis;
    private final Clock clock = Clock.systemUTC();

    DailyQuota(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /**
     * Consumes one unit of the user's quota.
     *
     * @param action short name of the metered operation, e.g. {@code quiz}
     * @param userId authenticated subject
     * @param limit maximum units per UTC day
     * @throws ApiException 429 when the quota is used up, 503 when Redis is unavailable
     */
    public void consume(String action, String userId, int limit) {
        long used;
        try {
            var key = key(action, userId);
            var count = redis.opsForValue().increment(key);
            used = count == null ? Long.MAX_VALUE : count;
            if (used == 1) {
                redis.expire(key, Duration.ofDays(2));
            }
        } catch (DataAccessException ex) {
            throw ApiException.unavailable("Rate limiting is temporarily unavailable", ex);
        }
        if (used > limit) {
            throw ApiException.tooManyRequests(
                    "Daily limit of " + limit + " reached. It resets at 00:00 UTC.", secondsUntilReset());
        }
    }

    /** Gives a unit back when the metered operation could not be started. */
    public void refund(String action, String userId) {
        redis.opsForValue().decrement(key(action, userId));
    }

    private String key(String action, String userId) {
        return "ratelimit:" + action + ":" + userId + ":" + LocalDate.now(clock);
    }

    private long secondsUntilReset() {
        var midnight = LocalDate.now(clock).plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        return Duration.between(clock.instant(), midnight).toSeconds();
    }
}
