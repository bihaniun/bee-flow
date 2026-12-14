package org.ubee.beeflow.engine.auth;

import java.util.List;
import java.util.Objects;

/**
 * Non-secret auth operation configuration. Secrets live in the vault under {@link
 * #credentialAlias()}.
 */
public record OutboundAuthConfig(
    AuthType authType,
    String credentialAlias,
    String tokenUri,
    String grantType,
    List<String> scopes,
    String loginUrl,
    String loginMethod,
    String tokenJsonPath,
    String expiresInJsonPath,
    String tokenHeaderName,
    long skewSeconds,
    String headerName,
    String valuePrefix,
    long staticTtlSeconds) {

  public OutboundAuthConfig {
    Objects.requireNonNull(authType, "authType");
    if (credentialAlias == null || credentialAlias.isBlank()) {
      throw new IllegalArgumentException("credentialAlias must not be blank");
    }
    if (scopes == null) {
      scopes = List.of();
    } else {
      scopes = List.copyOf(scopes);
    }
    if (grantType == null || grantType.isBlank()) {
      grantType = "client_credentials";
    }
    if (loginMethod == null || loginMethod.isBlank()) {
      loginMethod = "POST";
    }
    if (tokenJsonPath == null || tokenJsonPath.isBlank()) {
      tokenJsonPath = "$.access_token";
    }
    if (expiresInJsonPath == null || expiresInJsonPath.isBlank()) {
      expiresInJsonPath = "$.expires_in";
    }
    if (skewSeconds < 0) {
      skewSeconds = 30;
    }
    if (headerName == null || headerName.isBlank()) {
      headerName = "Authorization";
    }
    if (valuePrefix == null) {
      valuePrefix = "Bearer ";
    }
    if (staticTtlSeconds <= 0) {
      staticTtlSeconds = 86_400L;
    }
  }

  public static OutboundAuthConfig staticAuth(String credentialAlias) {
    return new OutboundAuthConfig(
        AuthType.STATIC,
        credentialAlias,
        null,
        null,
        List.of(),
        null,
        null,
        null,
        null,
        null,
        30,
        "Authorization",
        "Bearer ",
        86_400L);
  }
}
