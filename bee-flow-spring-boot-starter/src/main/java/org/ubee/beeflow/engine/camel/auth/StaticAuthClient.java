package org.ubee.beeflow.engine.camel.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import org.ubee.beeflow.engine.auth.AuthTokenEnsuringClient;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.auth.TokenRefreshGate;
import org.ubee.beeflow.engine.spi.SecretProvider;

/** STATIC mode: resolve vault secret and cache as outbound token with configured TTL. */
public class StaticAuthClient extends AuthTokenEnsuringClient {

  private final SecretProvider secrets;
  private final ObjectMapper objectMapper;
  private final Clock clock;

  public StaticAuthClient(
      OutboundTokenStore store,
      TokenRefreshGate gate,
      Clock clock,
      SecretProvider secrets,
      ObjectMapper objectMapper) {
    super(store, gate, clock);
    this.secrets = secrets;
    this.objectMapper = objectMapper;
    this.clock = clock;
  }

  @Override
  protected OutboundToken mint(String authNodeId, OutboundAuthConfig config) {
    String decrypted = secrets.resolve(config.credentialAlias());
    String token = VaultSecretJson.requireToken(decrypted, objectMapper);
    Instant expiresAt = clock.instant().plusSeconds(config.staticTtlSeconds());
    return new OutboundToken(token, expiresAt);
  }
}
