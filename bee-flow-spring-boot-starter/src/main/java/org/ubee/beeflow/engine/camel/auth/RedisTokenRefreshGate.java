package org.ubee.beeflow.engine.camel.auth;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;
import org.ubee.beeflow.engine.auth.TokenRefreshGate;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Per-key single-flight: JVM lock plus Redis {@code SET NX} for multi-instance coordination.
 */
public class RedisTokenRefreshGate implements TokenRefreshGate {

  public static final String LOCK_PREFIX = "beeflow:outbound-token-lock:";
  private static final Duration LOCK_TTL = Duration.ofSeconds(30);
  private static final long WAIT_MS = 50;
  private static final int MAX_WAIT_ATTEMPTS = 200;

  private final StringRedisTemplate redis;
  private final ConcurrentHashMap<String, ReentrantLock> localLocks = new ConcurrentHashMap<>();

  public RedisTokenRefreshGate(StringRedisTemplate redis) {
    this.redis = Objects.requireNonNull(redis, "redis");
  }

  @Override
  public <T> T runSingleFlight(String key, Callable<T> action) throws Exception {
    if (key == null || key.isBlank()) {
      throw new IllegalArgumentException("key must not be blank");
    }
    Objects.requireNonNull(action, "action");
    ReentrantLock local = localLocks.computeIfAbsent(key, k -> new ReentrantLock());
    local.lock();
    try {
      acquireRedisLock(key);
      try {
        return action.call();
      } finally {
        releaseRedisLock(key);
      }
    } finally {
      local.unlock();
    }
  }

  private void acquireRedisLock(String key) throws InterruptedException {
    String lockKey = LOCK_PREFIX + key;
    for (int i = 0; i < MAX_WAIT_ATTEMPTS; i++) {
      Boolean ok = redis.opsForValue().setIfAbsent(lockKey, "1", LOCK_TTL);
      if (Boolean.TRUE.equals(ok)) {
        return;
      }
      TimeUnit.MILLISECONDS.sleep(WAIT_MS);
    }
    throw new IllegalStateException("Timed out acquiring token refresh lock for " + key);
  }

  private void releaseRedisLock(String key) {
    redis.delete(LOCK_PREFIX + key);
  }
}
