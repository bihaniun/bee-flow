package org.ubee.beeflow.engine.draftassist;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class DraftProposeServiceTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();
  private static final String MODEL = "qwen2.5-coder:7b";

  private static String fixture;
  private static String platformPrompt;
  private static String schema;

  @BeforeAll
  static void loadResources() throws Exception {
    fixture = readClasspath("/draftassist/petstore-lite.json");
    platformPrompt =
        Files.readString(
            Path.of("src/main/resources/draftassist/platform-system-prompt.txt"),
            StandardCharsets.UTF_8);
    schema = readClasspath("/draftassist/draft-bundle-v1.schema.json");
  }

  @Test
  void llmDisabledReturnsAssemblerBundleWithoutCallingBackend() throws Exception {
    RecordingBackend backend = RecordingBackend.returning("should-not-be-called");
    DraftProposeService service = service(false, backend);

    DraftBundle result = service.propose(fixture, "POST", "/pets", List.of(), null);

    assertThat(result.schemaVersion()).isEqualTo("draft_bundle_v1");
    assertThat(result.llm().used()).isFalse();
    assertThat(result.route().routeYaml()).isNotBlank();
    assertThat(new DraftBundleValidator().validate(result).ok()).isTrue();
    assertThat(backend.calls.get()).isZero();
  }

  @Test
  void llmRefineReplacesFromMappingAndMarksLlmUsed() throws Exception {
    DraftBundle assembled = assembled("POST", "/pets", List.of());
    ObjectNode refined = (ObjectNode) MAPPER.valueToTree(assembled);
    ObjectNode shift =
        (ObjectNode) refined.get("fromMapping").get("spec").get(0).get("spec");
    shift.put("llmRefineMarker", "enrichedData.lastError");
    RecordingBackend backend = RecordingBackend.returning(MAPPER.writeValueAsString(refined));
    DraftProposeService service = service(true, backend);

    DraftBundle result = service.propose(fixture, "POST", "/pets", List.of(), null);

    String fromSpec = MAPPER.writeValueAsString(result.fromMapping().spec());
    assertThat(fromSpec).contains("enrichedData.lastError");
    assertThat(fromSpec).contains("llmRefineMarker");
    assertThat(result.llm().used()).isTrue();
    assertThat(result.llm().model()).isEqualTo(MODEL);
    assertThat(result.llm().backend()).isEqualTo(backend.id());
    assertThat(result.schemaVersion()).isEqualTo("draft_bundle_v1");
    assertThat(result.warnings()).containsAll(assembled.warnings());
    assertThat(new DraftBundleValidator().validate(result).ok()).isTrue();
  }

  @Test
  void invalidJsonFallsBackToAssemblerWithWarning() throws Exception {
    RecordingBackend backend = RecordingBackend.returning("not-json");
    DraftBundle assembled = assembled("POST", "/pets", List.of());
    DraftProposeService service = service(true, backend);

    DraftBundle result = service.propose(fixture, "POST", "/pets", List.of(), null);

    assertThat(result.llm().used()).isFalse();
    assertThat(result.route().routeYaml()).isEqualTo(assembled.route().routeYaml());
    assertThat(result.warnings()).anyMatch(w -> w.contains("LLM refine failed"));
    assertThat(new DraftBundleValidator().validate(result).ok()).isTrue();
  }

  @Test
  void secretBearingLlmYamlFallsBackToAssemblerWithWarning() throws Exception {
    DraftBundle assembled = assembled("POST", "/pets", List.of());
    ObjectNode secret = (ObjectNode) MAPPER.valueToTree(assembled);
    ((ObjectNode) secret.get("route"))
        .put(
            "routeYaml",
            assembled.route().routeYaml()
                + "\nAuthorization: Bearer eyJhbGciOiJIUzI1NiJ9.aaa.bbb");
    RecordingBackend backend = RecordingBackend.returning(MAPPER.writeValueAsString(secret));
    DraftProposeService service = service(true, backend);

    DraftBundle result = service.propose(fixture, "POST", "/pets", List.of(), null);

    assertThat(result.llm().used()).isFalse();
    assertThat(result.route().routeYaml()).isEqualTo(assembled.route().routeYaml());
    assertThat(result.route().routeYaml()).doesNotContain("eyJhbGciOiJIUzI1NiJ9");
    assertThat(result.warnings()).anyMatch(w -> w.contains("LLM refine failed"));
  }

  @Test
  void imfCatalogPathsReachAssemblerAndPrompt() throws Exception {
    List<String> imfPaths = List.of("enrichedData.pet.id");

    DraftBundle assembled =
        service(false, new NoopInferenceBackend())
            .propose(fixture, "POST", "/pets", imfPaths, "keep catalog");
    assertThat(MAPPER.writeValueAsString(assembled.fromMapping().spec()))
        .contains("enrichedData.pet.id");

    DraftBundle baseline = assembled("POST", "/pets", imfPaths);
    RecordingBackend backend =
        RecordingBackend.returning(MAPPER.writeValueAsString(baseline));
    DraftBundle refined =
        service(true, backend).propose(fixture, "POST", "/pets", imfPaths, "keep catalog");

    assertThat(backend.userPrompt).contains("<<<IMF_CATALOG>>>");
    assertThat(backend.userPrompt).contains("<<<END_IMF_CATALOG>>>");
    String catalog =
        sliceBetween(backend.userPrompt, "<<<IMF_CATALOG>>>", "<<<END_IMF_CATALOG>>>");
    assertThat(catalog).contains("enrichedData.pet.id");
    assertThat(refined.schemaVersion()).isEqualTo("draft_bundle_v1");
  }

  @Test
  void inferenceExceptionFallsBackToAssemblerWithWarning() throws Exception {
    RecordingBackend backend = RecordingBackend.throwing(new InferenceException("llm down"));
    DraftBundle assembled = assembled("GET", "/pets", List.of());
    DraftProposeService service = service(true, backend);

    DraftBundle result = service.propose(fixture, "GET", "/pets", List.of(), null);

    assertThat(result.llm().used()).isFalse();
    assertThat(result.route().routeYaml()).isEqualTo(assembled.route().routeYaml());
    assertThat(result.warnings()).anyMatch(w -> w.contains("LLM refine failed"));
    assertThat(new DraftBundleValidator().validate(result).ok()).isTrue();
  }

  private static DraftProposeService service(boolean llmEnabled, InferenceBackend backend) {
    return new DraftProposeService(
        new OpenApiDocumentParser(),
        new DraftAssembler(),
        new PromptStackBuilder(),
        new DraftBundleValidator(),
        backend,
        llmEnabled,
        MODEL,
        platformPrompt,
        schema,
        DraftAssistPrefs::defaults);
  }

  private static DraftBundle assembled(String method, String path, List<String> imfPaths)
      throws Exception {
    OperationExtract extract = new OpenApiDocumentParser().extract(fixture, method, path);
    return new DraftAssembler().assemble(extract, DraftAssistPrefs.defaults(), imfPaths);
  }

  private static String readClasspath(String resource) throws Exception {
    try (var in = DraftProposeServiceTest.class.getResourceAsStream(resource)) {
      assertThat(in).isNotNull();
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static String sliceBetween(String text, String start, String end) {
    int from = text.indexOf(start);
    int to = text.indexOf(end);
    assertThat(from).isGreaterThanOrEqualTo(0);
    assertThat(to).isGreaterThan(from);
    return text.substring(from + start.length(), to);
  }

  private static final class RecordingBackend implements InferenceBackend {
    private final String id;
    private final Optional<String> response;
    private final RuntimeException error;
    private final AtomicInteger calls = new AtomicInteger();
    private String userPrompt;

    private RecordingBackend(String id, Optional<String> response, RuntimeException error) {
      this.id = id;
      this.response = response;
      this.error = error;
    }

    static RecordingBackend returning(String json) {
      return new RecordingBackend("fake", Optional.ofNullable(json), null);
    }

    static RecordingBackend throwing(RuntimeException error) {
      return new RecordingBackend("fake", Optional.empty(), error);
    }

    @Override
    public String id() {
      return id;
    }

    @Override
    public Optional<String> completeJson(String systemPrompt, String userPrompt, String jsonSchema) {
      calls.incrementAndGet();
      this.userPrompt = userPrompt;
      if (error != null) {
        throw error;
      }
      return response;
    }
  }
}
