package org.ubee.beeflow.engine.camel.auth;

import java.time.Duration;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/** Redis-backed cache for outbound session / OAuth tokens. */
@Service
public class SessionTokenService {

  private final StringRedisTemplate redis;

  public SessionTokenService(StringRedisTemplate redis) {
    this.redis = redis;
  }

  public Optional<String> get(String key) {
    requireKey(key);
    return Optional.ofNullable(redis.opsForValue().get(key));
  }

  public void put(String key, String token, Duration ttl) {
    requireKey(key);
    if (token == null || token.isBlank()) {
      throw new IllegalArgumentException("token must not be blank");
    }
    if (ttl == null || ttl.isZero() || ttl.isNegative()) {
      throw new IllegalArgumentException("ttl must be positive");
    }
    redis.opsForValue().set(key, token, ttl);
  }

  private static void requireKey(String key) {
    if (key == null || key.isBlank()) {
      throw new IllegalArgumentException("key must not be blank");
    }
  }
}
