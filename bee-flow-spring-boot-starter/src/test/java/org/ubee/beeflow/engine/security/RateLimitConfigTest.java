package org.ubee.beeflow.engine.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.lettuce.core.RedisURI;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;

class RateLimitConfigTest {

  @Test
  void buildRedisUriIncludesAuthDbAndSslWhenConfigured() {
    RedisProperties props = new RedisProperties();
    props.setHost("redis.example");
    props.setPort(6380);
    props.setPassword("s3cret");
    props.setDatabase(2);
    props.getSsl().setEnabled(true);

    RedisURI uri = RateLimitConfig.buildRedisUri(props);

    assertThat(uri.getHost()).isEqualTo("redis.example");
    assertThat(uri.getPort()).isEqualTo(6380);
    assertThat(uri.getDatabase()).isEqualTo(2);
    assertThat(uri.getPassword()).isEqualTo("s3cret".toCharArray());
    assertThat(uri.isSsl()).isTrue();
  }

  @Test
  void buildRedisUriOmitsPasswordWhenBlank() {
    RedisProperties props = new RedisProperties();
    props.setHost("localhost");
    props.setPort(6379);

    RedisURI uri = RateLimitConfig.buildRedisUri(props);

    assertThat(uri.getPassword()).isNull();
    assertThat(uri.isSsl()).isFalse();
  }
}
