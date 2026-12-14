package org.ubee.beeflow.engine.camel.auth;

import java.util.Objects;
import org.ubee.beeflow.engine.auth.AuthType;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundToken;

/** Dispatches ensure to the mode-specific client based on {@link AuthType}. */
public class OutboundAuthClientRouter {

  private final AuthConfigRegistry registry;
  private final StaticAuthClient staticAuthClient;
  private final OAuth2AuthClient oauth2AuthClient;
  private final CustomLoginAuthClient customLoginAuthClient;

  public OutboundAuthClientRouter(
      AuthConfigRegistry registry,
      StaticAuthClient staticAuthClient,
      OAuth2AuthClient oauth2AuthClient,
      CustomLoginAuthClient customLoginAuthClient) {
    this.registry = Objects.requireNonNull(registry);
    this.staticAuthClient = Objects.requireNonNull(staticAuthClient);
    this.oauth2AuthClient = Objects.requireNonNull(oauth2AuthClient);
    this.customLoginAuthClient = Objects.requireNonNull(customLoginAuthClient);
  }

  public OutboundToken ensure(String authNodeId) {
    OutboundAuthConfig config =
        registry
            .get(authNodeId)
            .orElseThrow(
                () ->
                    new IllegalArgumentException(
                        "No auth_config registered for auth operation: " + authNodeId));
    return switch (config.authType()) {
      case STATIC -> staticAuthClient.ensureValidToken(authNodeId, config);
      case OAUTH2 -> oauth2AuthClient.ensureValidToken(authNodeId, config);
      case CUSTOM_LOGIN -> customLoginAuthClient.ensureValidToken(authNodeId, config);
    };
  }
}
