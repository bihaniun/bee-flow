package org.ubee.beeflow.engine.security;

import io.github.bucket4j.distributed.ExpirationAfterWriteStrategy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import io.github.bucket4j.redis.lettuce.Bucket4jLettuce;
import io.lettuce.core.RedisClient;
import io.lettuce.core.RedisURI;
import io.lettuce.core.api.StatefulRedisConnection;
import io.lettuce.core.codec.ByteArrayCodec;
import io.lettuce.core.codec.RedisCodec;
import io.lettuce.core.codec.StringCodec;
import java.time.Duration;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/** Bucket4j Redis (Lettuce) proxy manager for distributed rate limiting. */
@Configuration(proxyBeanMethods = false)
public class RateLimitConfig {

  @Bean(destroyMethod = "shutdown")
  RedisClient bucket4jRedisClient(RedisProperties redis) {
    return RedisClient.create(buildRedisUri(redis));
  }

  /** Builds Lettuce URI from the same Spring Redis properties used by {@code StringRedisTemplate}. */
  static RedisURI buildRedisUri(RedisProperties redis) {
    RedisURI.Builder builder =
        RedisURI.builder()
            .withHost(redis.getHost() != null ? redis.getHost() : "localhost")
            .withPort(redis.getPort())
            .withDatabase(redis.getDatabase());
    if (StringUtils.hasText(redis.getPassword())) {
      builder.withPassword(redis.getPassword().toCharArray());
    }
    if (redis.getSsl() != null && redis.getSsl().isEnabled()) {
      builder.withSsl(true);
    }
    return builder.build();
  }

  @Bean(destroyMethod = "close")
  StatefulRedisConnection<String, byte[]> bucket4jRedisConnection(RedisClient bucket4jRedisClient) {
    RedisCodec<String, byte[]> codec = RedisCodec.of(StringCodec.UTF8, ByteArrayCodec.INSTANCE);
    return bucket4jRedisClient.connect(codec);
  }

  @Bean
  ProxyManager<String> rateLimitProxyManager(
      StatefulRedisConnection<String, byte[]> bucket4jRedisConnection) {
    return Bucket4jLettuce.casBasedBuilder(bucket4jRedisConnection)
        .expirationAfterWrite(
            ExpirationAfterWriteStrategy.basedOnTimeForRefillingBucketUpToMax(
                Duration.ofSeconds(10)))
        .build();
  }
}
