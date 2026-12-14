package org.ubee.beeflow.engine.auth;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Shared ensure algorithm: cache hit → return; else single-flight mint, apply write-time skew, put.
 */
public abstract class AuthTokenEnsuringClient implements OutboundAuthClient {

  private static final Duration MIN_TTL = Duration.ofSeconds(5);

  private final OutboundTokenStore store;
  private final TokenRefreshGate gate;
  private final Clock clock;

  protected AuthTokenEnsuringClient(
      OutboundTokenStore store, TokenRefreshGate gate, Clock clock) {
    this.store = Objects.requireNonNull(store, "store");
    this.gate = Objects.requireNonNull(gate, "gate");
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public final OutboundToken ensureValidToken(String authNodeId, OutboundAuthConfig config) {
    requireNodeId(authNodeId);
    Objects.requireNonNull(config, "config");
    Instant now = clock.instant();
    Optional<OutboundToken> cached = store.get(authNodeId);
    if (cached.isPresent() && cached.get().isValidAt(now)) {
      return cached.get();
    }
    try {
      return gate.runSingleFlight(authNodeId, () -> ensureUnderLock(authNodeId, config));
    } catch (RuntimeException e) {
      throw e;
    } catch (Exception e) {
      throw new IllegalStateException("Failed to ensure outbound token for " + authNodeId, e);
    }
  }

  private OutboundToken ensureUnderLock(String authNodeId, OutboundAuthConfig config) {
    Instant now = clock.instant();
    Optional<OutboundToken> cached = store.get(authNodeId);
    if (cached.isPresent() && cached.get().isValidAt(now)) {
      return cached.get();
    }
    OutboundToken minted = mint(authNodeId, config);
    Instant effective =
        TokenExpiryPolicy.effectiveExpiresAt(
            minted.expiresAt(), Duration.ofSeconds(config.skewSeconds()), now, MIN_TTL);
    OutboundToken stored = new OutboundToken(minted.accessToken(), effective);
    store.put(authNodeId, stored);
    return stored;
  }

  protected abstract OutboundToken mint(String authNodeId, OutboundAuthConfig config);

  private static void requireNodeId(String authNodeId) {
    if (authNodeId == null || authNodeId.isBlank()) {
      throw new IllegalArgumentException("authNodeId must not be blank");
    }
  }
}
