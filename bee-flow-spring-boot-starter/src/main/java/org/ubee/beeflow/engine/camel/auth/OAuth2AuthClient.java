package org.ubee.beeflow.engine.camel.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import org.ubee.beeflow.engine.auth.AuthTokenEnsuringClient;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.auth.TokenRefreshGate;
import org.ubee.beeflow.engine.spi.SecretProvider;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.InMemoryOAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProvider;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;

/** OAUTH2 mode via Spring {@code OAuth2AuthorizedClientManager} (client_credentials). */
public class OAuth2AuthClient extends AuthTokenEnsuringClient {

  private final SecretProvider secrets;
  private final ObjectMapper objectMapper;

  public OAuth2AuthClient(
      OutboundTokenStore store,
      TokenRefreshGate gate,
      Clock clock,
      SecretProvider secrets,
      ObjectMapper objectMapper) {
    super(store, gate, clock);
    this.secrets = secrets;
    this.objectMapper = objectMapper;
  }

  @Override
  protected OutboundToken mint(String authNodeId, OutboundAuthConfig config) {
    if (config.tokenUri() == null || config.tokenUri().isBlank()) {
      throw new IllegalArgumentException("tokenUri is required for OAUTH2 auth");
    }
    JsonNode vault = VaultSecretJson.parseObject(secrets.resolve(config.credentialAlias()), objectMapper);
    String clientId = VaultSecretJson.requireField(vault, "clientId");
    String clientSecret = VaultSecretJson.requireField(vault, "clientSecret");

    ClientRegistration.Builder builder =
        ClientRegistration.withRegistrationId(authNodeId)
            .tokenUri(config.tokenUri())
            .clientId(clientId)
            .clientSecret(clientSecret)
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS);
    List<String> scopes = config.scopes();
    if (scopes != null && !scopes.isEmpty()) {
      builder.scope(new HashSet<>(scopes));
    }
    ClientRegistration registration = builder.build();

    InMemoryClientRegistrationRepository registrations =
        new InMemoryClientRegistrationRepository(registration);
    InMemoryOAuth2AuthorizedClientService clientService =
        new InMemoryOAuth2AuthorizedClientService(registrations);
    OAuth2AuthorizedClientProvider provider =
        OAuth2AuthorizedClientProviderBuilder.builder().clientCredentials().refreshToken().build();
    AuthorizedClientServiceOAuth2AuthorizedClientManager manager =
        new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, clientService);
    manager.setAuthorizedClientProvider(provider);

    OAuth2AuthorizeRequest request =
        OAuth2AuthorizeRequest.withClientRegistrationId(authNodeId)
            .principal("beeflow-outbound")
            .build();
    OAuth2AuthorizedClient authorized = manager.authorize(request);
    if (authorized == null || authorized.getAccessToken() == null) {
      throw new IllegalStateException("OAuth2 authorize returned no access token for " + authNodeId);
    }
    Instant expiresAt = authorized.getAccessToken().getExpiresAt();
    if (expiresAt == null) {
      expiresAt = Instant.now().plusSeconds(3600);
    }
    return new OutboundToken(authorized.getAccessToken().getTokenValue(), expiresAt);
  }
}
