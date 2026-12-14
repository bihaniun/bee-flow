package org.ubee.beeflow.engine.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/** Write-time skew helpers — readers must not re-apply skew. */
public final class TokenExpiryPolicy {

  private TokenExpiryPolicy() {}

  /**
   * Returns {@code actualExpiresAt - skew}, floored at {@code now + minTtl} so Redis never gets a
   * non-positive TTL after skew.
   */
  public static Instant effectiveExpiresAt(
      Instant actualExpiresAt, Duration skew, Instant now, Duration minTtl) {
    Objects.requireNonNull(actualExpiresAt, "actualExpiresAt");
    Objects.requireNonNull(skew, "skew");
    Objects.requireNonNull(now, "now");
    Objects.requireNonNull(minTtl, "minTtl");
    Instant skewed = actualExpiresAt.minus(skew);
    Instant floor = now.plus(minTtl);
    return skewed.isAfter(floor) ? skewed : floor;
  }
}
