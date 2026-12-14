package org.ubee.beeflow.engine.camel.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class SessionTokenServiceTest {

  private static final String DEMO_KEY = "session:demo";

  @Autowired private SessionTokenService sessions;
  @Autowired private StringRedisTemplate redis;

  @BeforeEach
  void clearDemoKey() {
    redis.delete(DEMO_KEY);
  }

  @Test
  void putGetRoundTrip() {
    String key = "session:rt-" + UUID.randomUUID();
    sessions.put(key, "token-abc", Duration.ofMinutes(5));

    assertThat(sessions.get(key)).contains("token-abc");
  }

  @Test
  void getMissingReturnsEmpty() {
    assertThat(sessions.get("session:missing-" + UUID.randomUUID())).isEmpty();
  }

  @Test
  void putRejectsInvalidArgs() {
    assertThrows(IllegalArgumentException.class, () -> sessions.put(null, "t", Duration.ofSeconds(1)));
    assertThrows(IllegalArgumentException.class, () -> sessions.put("  ", "t", Duration.ofSeconds(1)));
    assertThrows(IllegalArgumentException.class, () -> sessions.put("k", null, Duration.ofSeconds(1)));
    assertThrows(IllegalArgumentException.class, () -> sessions.put("k", "  ", Duration.ofSeconds(1)));
    assertThrows(IllegalArgumentException.class, () -> sessions.put("k", "t", null));
    assertThrows(IllegalArgumentException.class, () -> sessions.put("k", "t", Duration.ZERO));
    assertThrows(IllegalArgumentException.class, () -> sessions.put("k", "t", Duration.ofSeconds(-1)));
  }

  @Test
  void getRejectsBlankKey() {
    assertThrows(IllegalArgumentException.class, () -> sessions.get(null));
    assertThrows(IllegalArgumentException.class, () -> sessions.get("  "));
  }

  @Test
  void entryExpiresAfterTtl() {
    String key = "session:exp-" + UUID.randomUUID();
    sessions.put(key, "short-lived", Duration.ofSeconds(1));

    assertThat(sessions.get(key)).contains("short-lived");

    await()
        .atMost(Duration.ofSeconds(5))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() -> assertThat(sessions.get(key)).isEmpty());
  }

}
