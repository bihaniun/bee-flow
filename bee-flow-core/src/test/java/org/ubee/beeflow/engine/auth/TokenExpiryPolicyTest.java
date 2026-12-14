package org.ubee.beeflow.engine.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TokenExpiryPolicyTest {

  @Test
  void subtractsSkewAtWriteTime() {
    Instant actual = Instant.parse("2026-12-09T12:01:00Z");
    Instant now = Instant.parse("2026-12-09T12:00:00Z");
    Instant effective =
        TokenExpiryPolicy.effectiveExpiresAt(
            actual, Duration.ofSeconds(30), now, Duration.ofSeconds(5));
    assertThat(effective).isEqualTo(Instant.parse("2026-12-09T12:00:30Z"));
  }

  @Test
  void floorsAtNowPlusMinTtlWhenSkewWouldExpireImmediately() {
    Instant actual = Instant.parse("2026-12-09T12:00:10Z");
    Instant now = Instant.parse("2026-12-09T12:00:00Z");
    Instant effective =
        TokenExpiryPolicy.effectiveExpiresAt(
            actual, Duration.ofSeconds(30), now, Duration.ofSeconds(5));
    assertThat(effective).isEqualTo(now.plusSeconds(5));
  }
}
