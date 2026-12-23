package org.ubee.beeflow.engine.draftassist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HttpInferenceBackendTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String INNER_JSON = "{\"schemaVersion\":\"draft_bundle_v1\"}";
  private static final String MODEL = "test-coder:7b";
  private static final Duration TIMEOUT = Duration.ofSeconds(5);
  private static final String SYSTEM_PROMPT = "system rules";
  private static final String USER_PROMPT = "user request";
  private static final String JSON_SCHEMA = "{\"type\":\"object\"}";

  private HttpServer server;
  private ExecutorService serverExecutor;

  @AfterEach
  void stopServer() {
    if (server != null) {
      server.stop(0);
      server = null;
    }
    if (serverExecutor != null) {
      serverExecutor.shutdownNow();
      serverExecutor = null;
    }
  }

  @Test
  void completeJsonReturnsInnerMessageContentOnSuccess() throws Exception {
    AtomicReference<String> path = new AtomicReference<>();
    AtomicReference<String> requestBody = new AtomicReference<>();
    startServer(
        exchange -> {
          path.set(exchange.getRequestURI().getPath());
          requestBody.set(readBody(exchange.getRequestBody()));
          byte[] response = ollamaEnvelope(INNER_JSON).getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });

    HttpInferenceBackend backend = backend(TIMEOUT);
    Optional<String> result = backend.completeJson(SYSTEM_PROMPT, USER_PROMPT, JSON_SCHEMA);

    assertThat(backend.id()).isEqualTo("ollama");
    assertThat(result).contains(INNER_JSON);
    assertThat(path.get()).isEqualTo("/api/chat");

    JsonNode outbound = MAPPER.readTree(requestBody.get());
    assertThat(outbound.path("model").asText()).isEqualTo(MODEL);
    assertThat(outbound.path("stream").asBoolean()).isFalse();
    assertThat(outbound.has("format")).isTrue();
    JsonNode format = outbound.get("format");
    assertThat(format.isObject() || (format.isTextual() && "json".equals(format.asText()))).isTrue();
    assertThat(outbound.path("messages").isArray()).isTrue();
    assertThat(outbound.path("messages")).hasSize(2);
    assertThat(outbound.path("messages").get(0).path("role").asText()).isEqualTo("system");
    assertThat(outbound.path("messages").get(0).path("content").asText()).isEqualTo(SYSTEM_PROMPT);
    assertThat(outbound.path("messages").get(1).path("role").asText()).isEqualTo("user");
    assertThat(outbound.path("messages").get(1).path("content").asText()).isEqualTo(USER_PROMPT);
  }

  @Test
  void completeJsonThrowsOnHttp500() throws Exception {
    startServer(
        exchange -> {
          byte[] response = "unavailable".getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(500, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });

    HttpInferenceBackend backend = backend(TIMEOUT);

    assertThatThrownBy(() -> backend.completeJson(SYSTEM_PROMPT, USER_PROMPT, JSON_SCHEMA))
        .isInstanceOf(InferenceException.class);
  }

  @Test
  void completeJsonThrowsWhenServerExceedsClientTimeout() throws Exception {
    startServer(
        exchange -> {
          try {
            Thread.sleep(2_000);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          byte[] response = ollamaEnvelope(INNER_JSON).getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, response.length);
          exchange.getResponseBody().write(response);
          exchange.close();
        });

    HttpInferenceBackend backend = backend(Duration.ofMillis(200));

    assertThatThrownBy(() -> backend.completeJson(SYSTEM_PROMPT, USER_PROMPT, JSON_SCHEMA))
        .isInstanceOf(InferenceException.class);
  }

  @Test
  void noopBackendReturnsEmptyAndNeverThrows() {
    NoopInferenceBackend noop = new NoopInferenceBackend();

    assertThat(noop.id()).isEqualTo("noop");
    assertThat(noop.completeJson("s", "u", "{}")).isEmpty();
  }

  @Test
  void draftBundleSchemaResourceExistsAndNamesDraftBundleV1() throws Exception {
    try (InputStream in =
        getClass().getResourceAsStream("/draftassist/draft-bundle-v1.schema.json")) {
      assertThat(in).isNotNull();
      String schema = new String(in.readAllBytes(), StandardCharsets.UTF_8);
      assertThat(schema).contains("draft_bundle_v1");
    }
  }

  private HttpInferenceBackend backend(Duration timeout) {
    String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
    return new HttpInferenceBackend(baseUrl, MODEL, timeout);
  }

  private void startServer(com.sun.net.httpserver.HttpHandler handler) throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext("/api/chat", handler);
    serverExecutor =
        Executors.newCachedThreadPool(
            runnable -> {
              Thread thread = new Thread(runnable);
              thread.setDaemon(true);
              return thread;
            });
    server.setExecutor(serverExecutor);
    server.start();
  }

  private static String readBody(InputStream in) throws IOException {
    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
  }

  private static String ollamaEnvelope(String content) throws IOException {
    return MAPPER.writeValueAsString(
        MAPPER
            .createObjectNode()
            .put("model", MODEL)
            .set(
                "message",
                MAPPER.createObjectNode().put("role", "assistant").put("content", content)));
  }
}
