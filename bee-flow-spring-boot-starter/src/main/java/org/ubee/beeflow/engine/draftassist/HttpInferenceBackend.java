package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Ollama {@code /api/chat} completion backend. Wire format v1 is Ollama chat only.
 */
public class HttpInferenceBackend implements InferenceBackend {

  private final String baseUrl;
  private final String model;
  private final Duration timeout;
  private final HttpClient httpClient;
  private final ObjectMapper objectMapper;

  public HttpInferenceBackend(String baseUrl, String model, Duration timeout) {
    this(
        baseUrl,
        model,
        timeout,
        HttpClient.newBuilder().connectTimeout(requireTimeout(timeout)).build());
  }

  public HttpInferenceBackend(
      String baseUrl, String model, Duration timeout, HttpClient httpClient) {
    this.baseUrl = trimTrailingSlash(Objects.requireNonNull(baseUrl, "baseUrl"));
    this.model = Objects.requireNonNull(model, "model");
    this.timeout = requireTimeout(timeout);
    this.httpClient = Objects.requireNonNull(httpClient, "httpClient");
    this.objectMapper = new ObjectMapper();
  }

  @Override
  public String id() {
    return "ollama";
  }

  @Override
  public Optional<String> completeJson(String systemPrompt, String userPrompt, String jsonSchema) {
    HttpRequest request =
        HttpRequest.newBuilder(URI.create(baseUrl + "/api/chat"))
            .timeout(timeout)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    requestBody(systemPrompt, userPrompt, jsonSchema), StandardCharsets.UTF_8))
            .build();

    HttpResponse<String> response;
    try {
      response =
          httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (IOException e) {
      throw new InferenceException("Inference HTTP request failed", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InferenceException("Inference HTTP request interrupted", e);
    }

    if (response.statusCode() < 200 || response.statusCode() >= 300) {
      throw new InferenceException("Inference HTTP " + response.statusCode());
    }
    return Optional.of(readAssistantContent(response.body()));
  }

  private String requestBody(String systemPrompt, String userPrompt, String jsonSchema) {
    ObjectNode root = objectMapper.createObjectNode();
    root.put("model", model);
    root.put("stream", false);
    root.set("format", formatNode(jsonSchema));
    ArrayNode messages = root.putArray("messages");
    messages.addObject().put("role", "system").put("content", nullToEmpty(systemPrompt));
    messages.addObject().put("role", "user").put("content", nullToEmpty(userPrompt));
    try {
      return objectMapper.writeValueAsString(root);
    } catch (JsonProcessingException e) {
      throw new InferenceException("Failed to serialize inference request", e);
    }
  }

  private JsonNode formatNode(String jsonSchema) {
    if (jsonSchema == null || jsonSchema.isBlank()) {
      return objectMapper.getNodeFactory().textNode("json");
    }
    try {
      JsonNode parsed = objectMapper.readTree(jsonSchema);
      if (parsed != null && parsed.isObject()) {
        return parsed;
      }
    } catch (IOException ignored) {
      // invalid schema falls back to Ollama JSON mode
    }
    return objectMapper.getNodeFactory().textNode("json");
  }

  private String readAssistantContent(String body) {
    JsonNode root;
    try {
      root = objectMapper.readTree(body);
    } catch (IOException e) {
      throw new InferenceException("Unparseable inference response", e);
    }
    JsonNode content = root.path("message").path("content");
    if (content.isMissingNode() || content.isNull()) {
      throw new InferenceException("Inference response missing message.content");
    }
    String text;
    try {
      text = content.isTextual() ? content.asText() : objectMapper.writeValueAsString(content);
    } catch (JsonProcessingException e) {
      throw new InferenceException("Unparseable inference response", e);
    }
    if (text == null || text.isBlank()) {
      throw new InferenceException("Inference response message.content is blank");
    }
    return text;
  }

  private static String trimTrailingSlash(String url) {
    if (url.endsWith("/")) {
      return url.substring(0, url.length() - 1);
    }
    return url;
  }

  private static Duration requireTimeout(Duration timeout) {
    return Objects.requireNonNull(timeout, "timeout");
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
