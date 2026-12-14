package org.ubee.beeflow.engine.camel.auth;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.springframework.data.redis.core.StringRedisTemplate;

/** Redis JSON store for outbound tokens keyed by {@code beeflow:outbound-token:<authNodeId>}. */
public class RedisOutboundTokenStore implements OutboundTokenStore {

  public static final String KEY_PREFIX = "beeflow:outbound-token:";

  private final StringRedisTemplate redis;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public RedisOutboundTokenStore(
      StringRedisTemplate redis, ObjectMapper objectMapper, Clock clock) {
    this.redis = Objects.requireNonNull(redis, "redis");
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public Optional<OutboundToken> get(String authNodeId) {
    String key = redisKey(authNodeId);
    String json = redis.opsForValue().get(key);
    if (json == null || json.isBlank()) {
      return Optional.empty();
    }
    try {
      TokenPayload payload = objectMapper.readValue(json, TokenPayload.class);
      return Optional.of(new OutboundToken(payload.accessToken(), Instant.parse(payload.expiresAt())));
    } catch (RuntimeException | JsonProcessingException e) {
      throw new IllegalStateException("Corrupt outbound token at " + key, e);
    }
  }

  @Override
  public void put(String authNodeId, OutboundToken token) {
    Objects.requireNonNull(token, "token");
    String key = redisKey(authNodeId);
    Instant now = clock.instant();
    Duration ttl = Duration.between(now, token.expiresAt());
    if (ttl.isZero() || ttl.isNegative()) {
      throw new IllegalArgumentException("token expiresAt must be after now");
    }
    try {
      String json =
          objectMapper.writeValueAsString(
              new TokenPayload(token.accessToken(), token.expiresAt().toString()));
      redis.opsForValue().set(key, json, ttl);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize outbound token", e);
    }
  }

  @Override
  public void evict(String authNodeId) {
    redis.delete(redisKey(authNodeId));
  }

  static String redisKey(String authNodeId) {
    if (authNodeId == null || authNodeId.isBlank()) {
      throw new IllegalArgumentException("authNodeId must not be blank");
    }
    return KEY_PREFIX + authNodeId;
  }

  record TokenPayload(String accessToken, String expiresAt) {}
}
