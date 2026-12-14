package org.ubee.beeflow.engine.camel.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class RedisOutboundTokenStoreIT {

  @Autowired private RedisOutboundTokenStore store;

  @Test
  void putGetRoundTrip() {
    String nodeId = "auth-rt-" + UUID.randomUUID();
    Instant expires = Instant.now().plusSeconds(60);
    store.put(nodeId, new OutboundToken("tok-abc", expires));

    assertThat(store.get(nodeId)).isPresent();
    assertThat(store.get(nodeId).get().accessToken()).isEqualTo("tok-abc");
  }

  @Test
  void entryExpiresAfterTtl() {
    String nodeId = "auth-exp-" + UUID.randomUUID();
    store.put(nodeId, new OutboundToken("short", Instant.now().plusSeconds(1)));

    assertThat(store.get(nodeId)).isPresent();
    await()
        .atMost(Duration.ofSeconds(5))
        .pollInterval(Duration.ofMillis(200))
        .untilAsserted(() -> assertThat(store.get(nodeId)).isEmpty());
  }

  @Test
  void evictRemovesKey() {
    String nodeId = "auth-evict-" + UUID.randomUUID();
    store.put(nodeId, new OutboundToken("gone", Instant.now().plusSeconds(60)));
    store.evict(nodeId);
    assertThat(store.get(nodeId)).isEmpty();
  }

  @Test
  void blankAuthNodeIdRejected() {
    assertThrows(IllegalArgumentException.class, () -> store.get("  "));
    assertThrows(
        IllegalArgumentException.class,
        () -> store.put(null, new OutboundToken("t", Instant.now().plusSeconds(10))));
  }
}
