package org.ubee.beeflow.engine.camel.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.ubee.beeflow.engine.auth.AuthTokenEnsuringClient;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.auth.TokenRefreshGate;
import org.ubee.beeflow.engine.spi.SecretProvider;

/** CUSTOM_LOGIN mode: HTTP login using vault JSON credentials. */
public class CustomLoginAuthClient extends AuthTokenEnsuringClient {

  private static final long DEFAULT_EXPIRES_IN_SECONDS = 1800L;

  private final SecretProvider secrets;
  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final HttpClient httpClient;

  public CustomLoginAuthClient(
      OutboundTokenStore store,
      TokenRefreshGate gate,
      Clock clock,
      SecretProvider secrets,
      ObjectMapper objectMapper) {
    this(store, gate, clock, secrets, objectMapper, HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
  }

  CustomLoginAuthClient(
      OutboundTokenStore store,
      TokenRefreshGate gate,
      Clock clock,
      SecretProvider secrets,
      ObjectMapper objectMapper,
      HttpClient httpClient) {
    super(store, gate, clock);
    this.secrets = secrets;
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.httpClient = httpClient;
  }

  @Override
  protected OutboundToken mint(String authNodeId, OutboundAuthConfig config) {
    if (config.loginUrl() == null || config.loginUrl().isBlank()) {
      throw new IllegalArgumentException("loginUrl is required for CUSTOM_LOGIN auth");
    }
    JsonNode vault = VaultSecretJson.parseObject(secrets.resolve(config.credentialAlias()), objectMapper);
    String body;
    try {
      body = objectMapper.writeValueAsString(vault);
    } catch (IOException e) {
      throw new IllegalStateException("Failed to serialize login body", e);
    }

    String method = config.loginMethod() == null ? "POST" : config.loginMethod().toUpperCase();
    HttpRequest.Builder req =
        HttpRequest.newBuilder(URI.create(config.loginUrl()))
            .timeout(Duration.ofSeconds(30))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json");
    if ("GET".equals(method)) {
      req.GET();
    } else {
      req.method(method, HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
    }

    HttpResponse<String> response;
    try {
      response = httpClient.send(req.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new IllegalStateException("Custom login HTTP failed for " + authNodeId, e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Custom login interrupted for " + authNodeId, e);
    }
    if (response.statusCode() < 200 || response.statusCode() >= 300) {
      throw new IllegalStateException(
          "Custom login HTTP " + response.statusCode() + " for " + authNodeId);
    }

    String accessToken = extractToken(config, response);
    long expiresIn = extractExpiresIn(config, response.body());
    Instant expiresAt = clock.instant().plusSeconds(expiresIn);
    return new OutboundToken(accessToken, expiresAt);
  }

  private String extractToken(OutboundAuthConfig config, HttpResponse<String> response) {
    if (config.tokenHeaderName() != null && !config.tokenHeaderName().isBlank()) {
      return response
          .headers()
          .firstValue(config.tokenHeaderName())
          .filter(v -> !v.isBlank())
          .orElseThrow(
              () ->
                  new IllegalStateException(
                      "Login response missing header " + config.tokenHeaderName()));
    }
    try {
      JsonNode root = objectMapper.readTree(response.body());
      String path = config.tokenJsonPath();
      JsonNode tokenNode = readPath(root, path);
      if (tokenNode == null || tokenNode.isNull() || tokenNode.asText().isBlank()) {
        throw new IllegalStateException("Login response missing token at " + path);
      }
      return tokenNode.asText();
    } catch (IOException e) {
      throw new IllegalStateException("Invalid login response JSON", e);
    }
  }

  private long extractExpiresIn(OutboundAuthConfig config, String body) {
    try {
      JsonNode root = objectMapper.readTree(body);
      JsonNode expires = readPath(root, config.expiresInJsonPath());
      if (expires != null && expires.isNumber()) {
        return Math.max(expires.asLong(), 1L);
      }
      if (expires != null && expires.isTextual()) {
        return Math.max(Long.parseLong(expires.asText()), 1L);
      }
    } catch (Exception ignored) {
      // fall through to default
    }
    return DEFAULT_EXPIRES_IN_SECONDS;
  }

  /** Minimal {@code $.a.b} reader (no filters). */
  static JsonNode readPath(JsonNode root, String jsonPath) {
    if (root == null || jsonPath == null || jsonPath.isBlank()) {
      return null;
    }
    String path = jsonPath.startsWith("$.") ? jsonPath.substring(2) : jsonPath;
    if (path.isBlank() || "$".equals(path)) {
      return root;
    }
    JsonNode cur = root;
    for (String part : path.split("\\.")) {
      if (cur == null) {
        return null;
      }
      cur = cur.get(part);
    }
    return cur;
  }
}
