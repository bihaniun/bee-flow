package org.ubee.beeflow.engine.auth;

import java.time.Instant;

/** Cached outbound access token with write-time-skewed expiry. */
public record OutboundToken(String accessToken, Instant expiresAt) {

  public OutboundToken {
    if (accessToken == null || accessToken.isBlank()) {
      throw new IllegalArgumentException("accessToken must not be blank");
    }
    if (expiresAt == null) {
      throw new IllegalArgumentException("expiresAt must not be null");
    }
  }

  public boolean isValidAt(Instant now) {
    return now.isBefore(expiresAt);
  }
}
