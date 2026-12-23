package org.ubee.beeflow.engine.draftassist;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.camel.transform.JoltMappingEngine;

class DraftAssemblerTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final DraftAssembler assembler = new DraftAssembler();
  private final DraftBundleValidator validator = new DraftBundleValidator();

  @Test
  void happyPathApiKeyGetAccountAssemblesValidBundle() throws Exception {
    DraftBundle bundle =
        assembler.assemble(getAccountApiKey(), DraftAssistPrefs.defaults(), List.of());

    assertThat(bundle.schemaVersion()).isEqualTo("draft_bundle_v1");
    assertThat(bundle.suggestedNodeId()).isEqualTo("task_accounts_getAccountById");
    assertThat(bundle.route().nodeId()).isEqualTo("task_accounts_getAccountById");
    assertThat(bundle.route().routeYaml()).contains("uri: direct:task_accounts_getAccountById");
    assertThat(bundle.route().routeYaml()).contains("      steps:");
    assertThat(bundle.route().routeYaml()).contains("httpMethod=GET");
    assertThat(bundle.route().routeYaml()).contains("https://placeholder.example/accounts/{id}");
    assertThat(bundle.route().routeYaml()).contains("{{cred:accounts-apikey}}");
    assertThat(bundle.route().routeYaml()).doesNotContain("secret");

    assertThat(bundle.credential()).isNotNull();
    assertThat(bundle.credential().alias()).isEqualTo("accounts-apikey");
    assertThat(bundle.credential().placeholderOnly()).isTrue();
    assertThat(bundle.credential().metadata()).containsEntry("authScheme", "apiKey");
    assertThat(bundle.credential().metadata()).containsEntry("in", "header");
    assertThat(bundle.credential().metadata()).containsEntry("name", "X-API-Key");

    assertThat(bundle.toMapping().engine()).isEqualTo("JOLT");
    assertThat(bundle.fromMapping().engine()).isEqualTo("JOLT");
    assertThat(bundle.toMapping().mappingId()).isEqualTo("to-accounts_getAccountById");
    assertThat(bundle.fromMapping().mappingId()).isEqualTo("from-accounts_getAccountById");
    assertJoltSpecArray(bundle.toMapping().spec());
    assertJoltSpecArray(bundle.fromMapping().spec());

    assertThat(bundle.llm().used()).isFalse();
    assertThat(bundle.llm().model()).isNullOrEmpty();
    assertThat(bundle.llm().backend()).isNullOrEmpty();

    DraftBundleValidator.Result result = validator.validate(bundle);
    assertThat(result.ok()).isTrue();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void fromMappingWritesErrorResponsesUnderDefaultErrorPrefix() throws Exception {
    DraftBundle bundle =
        assembler.assemble(getAccountApiKey(), DraftAssistPrefs.defaults(), List.of());

    String fromSpec = MAPPER.writeValueAsString(bundle.fromMapping().spec());
    assertThat(fromSpec).contains("enrichedData.lastError");
    assertThat(fromSpec).contains("status");
    assertThat(fromSpec).contains("body");

    Map<String, Object> errorBody =
        Map.of("status", 401, "body", "denied", "message", "unauthorized");
    Map<String, Object> transformed = transformFrom(bundle, errorBody);
    Map<String, Object> lastError = nestedMap(transformed, "enrichedData", "lastError");
    assertThat(lastError.get("status")).isEqualTo(401);
    assertThat(lastError.get("body")).isEqualTo("denied");
    assertThat(lastError.get("message")).isEqualTo("unauthorized");
  }

  @Test
  void fromMappingUsesCustomErrorPrefixAndImfCatalogPaths() throws Exception {
    DraftAssistPrefs prefs =
        new DraftAssistPrefs("enrichedData.vendorError", null, null, null, null);

    DraftBundle bundle =
        assembler.assemble(
            getAccountApiKey(), prefs, List.of("enrichedData.account.id", "enrichedData.account.iban"));

    String fromSpec = MAPPER.writeValueAsString(bundle.fromMapping().spec());
    assertThat(fromSpec).contains("enrichedData.vendorError");
    assertThat(fromSpec).contains("account.id");
    assertThat(fromSpec).contains("account.iban");

    Map<String, Object> errorBody =
        Map.of("status", 500, "body", "boom", "message", "internal");
    Map<String, Object> errorOut = transformFrom(bundle, errorBody);
    Map<String, Object> vendorError = nestedMap(errorOut, "enrichedData", "vendorError");
    assertThat(vendorError.get("status")).isEqualTo(500);
    assertThat(vendorError.get("body")).isEqualTo("boom");
    assertThat(vendorError.get("message")).isEqualTo("internal");

    Map<String, Object> successOut =
        transformFrom(bundle, Map.of("id", "acc-1", "iban", "DE89"));
    Map<String, Object> account = nestedMap(successOut, "enrichedData", "account");
    assertThat(account.get("id")).isEqualTo("acc-1");
    assertThat(account.get("iban")).isEqualTo("DE89");
  }

  @Test
  void requestJsonSchemaListsRequiredParametersAndBodyFields() throws Exception {
    JsonNode body =
        MAPPER.readTree(
            """
            {"type":"object","required":["name"],"properties":{"name":{"type":"string"}}}
            """);
    OperationExtract extract =
        new OperationExtract(
            "POST",
            "/accounts",
            "createAccount",
            "Create account",
            List.of(
                new OperationExtract.Parameter(
                    "id", "path", true, MAPPER.readTree("{\"type\":\"string\"}")),
                new OperationExtract.Parameter(
                    "trace", "query", false, MAPPER.readTree("{\"type\":\"string\"}"))),
            body,
            List.of(new OperationExtract.Response("201", "created", body)),
            List.of(
                new OperationExtract.SecurityScheme(
                    "apiKeyAuth", "apiKey", null, "header", "X-API-Key")));

    DraftBundle bundle = assembler.assemble(extract, DraftAssistPrefs.defaults(), List.of());

    assertThat(bundle.validation().requestJsonSchema()).isInstanceOf(Map.class);
    @SuppressWarnings("unchecked")
    Map<String, Object> schema = (Map<String, Object>) bundle.validation().requestJsonSchema();
    assertThat(schema.get("type")).isEqualTo("object");
    @SuppressWarnings("unchecked")
    List<String> required = (List<String>) schema.get("required");
    assertThat(required).contains("id", "name");
    assertThat(required).doesNotContain("trace");
  }

  @Test
  void oauth2OnlyOmitsCredentialAndWarns() throws Exception {
    OperationExtract extract =
        new OperationExtract(
            "GET",
            "/accounts/{id}",
            "getAccountById",
            "Get account",
            List.of(
                new OperationExtract.Parameter(
                    "id", "path", true, MAPPER.readTree("{\"type\":\"string\"}"))),
            null,
            List.of(
                new OperationExtract.Response("200", "ok", MAPPER.readTree("{\"type\":\"object\"}")),
                new OperationExtract.Response(
                    "401", "unauthorized", MAPPER.readTree("{\"type\":\"object\"}"))),
            List.of(new OperationExtract.SecurityScheme("oauth", "oauth2", null, null, null)));

    DraftBundle bundle = assembler.assemble(extract, DraftAssistPrefs.defaults(), List.of());

    assertThat(bundle.credential()).isNull();
    assertThat(bundle.warnings()).anyMatch(w -> w.toLowerCase().contains("oauth2"));
    assertThat(bundle.route().routeYaml()).doesNotContain("{{cred:");
    assertThat(validator.validate(bundle).ok()).isTrue();
  }

  @Test
  void httpBearerUsesAuthorizationPlaceholder() throws Exception {
    OperationExtract extract =
        new OperationExtract(
            "GET",
            "/accounts/{id}",
            "getAccountById",
            "Get account",
            List.of(
                new OperationExtract.Parameter(
                    "id", "path", true, MAPPER.readTree("{\"type\":\"string\"}"))),
            null,
            List.of(new OperationExtract.Response("200", "ok", MAPPER.readTree("{\"type\":\"object\"}"))),
            List.of(
                new OperationExtract.SecurityScheme(
                    "bearerAuth", "http", "bearer", "header", "Authorization")));

    DraftBundle bundle = assembler.assemble(extract, DraftAssistPrefs.defaults(), List.of());

    assertThat(bundle.credential().alias()).isEqualTo("accounts-bearer");
    assertThat(bundle.credential().placeholderOnly()).isTrue();
    assertThat(bundle.route().routeYaml()).contains("Authorization");
    assertThat(bundle.route().routeYaml()).contains("Bearer {{cred:accounts-bearer}}");
    assertThat(validator.validate(bundle).ok()).isTrue();
  }

  @Test
  void httpBasicIsPlaceholderOnly() throws Exception {
    OperationExtract extract =
        new OperationExtract(
            "GET",
            "/accounts/{id}",
            "getAccountById",
            "Get account",
            List.of(
                new OperationExtract.Parameter(
                    "id", "path", true, MAPPER.readTree("{\"type\":\"string\"}"))),
            null,
            List.of(new OperationExtract.Response("200", "ok", MAPPER.readTree("{\"type\":\"object\"}"))),
            List.of(
                new OperationExtract.SecurityScheme(
                    "basicAuth", "http", "basic", "header", "Authorization")));

    DraftBundle bundle = assembler.assemble(extract, DraftAssistPrefs.defaults(), List.of());

    assertThat(bundle.credential().alias()).isEqualTo("accounts-basic");
    assertThat(bundle.credential().placeholderOnly()).isTrue();
    assertThat(bundle.route().routeYaml()).contains("{{cred:accounts-basic}}");
    assertThat(bundle.route().routeYaml()).doesNotContain("password");
    assertThat(validator.validate(bundle).ok()).isTrue();
  }

  @Test
  void blankOperationIdFallsBackToMethodAndSanitizedPath() throws Exception {
    OperationExtract extract =
        new OperationExtract(
            "GET",
            "/accounts/{id}",
            "  ",
            "Get account",
            List.of(
                new OperationExtract.Parameter(
                    "id", "path", true, MAPPER.readTree("{\"type\":\"string\"}"))),
            null,
            List.of(new OperationExtract.Response("200", "ok", MAPPER.readTree("{\"type\":\"object\"}"))),
            List.of(
                new OperationExtract.SecurityScheme(
                    "apiKeyAuth", "apiKey", null, "header", "X-API-Key")));

    DraftBundle bundle = assembler.assemble(extract, DraftAssistPrefs.defaults(), List.of());

    assertThat(bundle.suggestedNodeId()).isEqualTo("task_accounts_GET_accounts_id");
    assertThat(validator.validate(bundle).ok()).isTrue();
  }

  @Test
  void missingVendorSegmentUsesVendorFallback() throws Exception {
    OperationExtract extract =
        new OperationExtract(
            "GET",
            "/{id}",
            "getById",
            "Get",
            List.of(
                new OperationExtract.Parameter(
                    "id", "path", true, MAPPER.readTree("{\"type\":\"string\"}"))),
            null,
            List.of(new OperationExtract.Response("200", "ok", MAPPER.readTree("{\"type\":\"object\"}"))),
            List.of(
                new OperationExtract.SecurityScheme(
                    "apiKeyAuth", "apiKey", null, "header", "X-API-Key")));

    DraftBundle bundle = assembler.assemble(extract, DraftAssistPrefs.defaults(), List.of());

    assertThat(bundle.suggestedNodeId()).isEqualTo("task_vendor_getById");
    assertThat(bundle.credential().alias()).isEqualTo("vendor-apikey");
  }

  @Test
  void toMappingShiftsPathParameterOntoWireName() throws Exception {
    DraftBundle bundle =
        assembler.assemble(getAccountApiKey(), DraftAssistPrefs.defaults(), List.of());

    String toSpec = MAPPER.writeValueAsString(bundle.toMapping().spec());
    assertThat(toSpec).contains("\"operation\":\"shift\"");
    assertThat(toSpec).contains("id");
  }

  private static OperationExtract getAccountApiKey() throws Exception {
    JsonNode ok = MAPPER.readTree("{\"type\":\"object\",\"properties\":{\"id\":{\"type\":\"string\"}}}");
    JsonNode err = MAPPER.readTree("{\"type\":\"object\",\"properties\":{\"message\":{\"type\":\"string\"}}}");
    return new OperationExtract(
        "GET",
        "/accounts/{id}",
        "getAccountById",
        "Get account by id",
        List.of(
            new OperationExtract.Parameter(
                "id", "path", true, MAPPER.readTree("{\"type\":\"string\"}"))),
        null,
        List.of(
            new OperationExtract.Response("200", "ok", ok),
            new OperationExtract.Response("401", "unauthorized", err),
            new OperationExtract.Response("500", "error", err)),
        List.of(
            new OperationExtract.SecurityScheme(
                "apiKeyAuth", "apiKey", null, "header", "X-API-Key")));
  }

  private static Map<String, Object> transformFrom(DraftBundle bundle, Object input)
      throws Exception {
    String specJson = MAPPER.writeValueAsString(bundle.fromMapping().spec());
    Object transformed = new JoltMappingEngine().transform(specJson, input);
    assertThat(transformed).isInstanceOf(Map.class);
    @SuppressWarnings("unchecked")
    Map<String, Object> out = (Map<String, Object>) transformed;
    return out;
  }

  private static Map<String, Object> nestedMap(Map<String, Object> root, String... path) {
    Object cursor = root;
    for (String key : path) {
      assertThat(cursor).isInstanceOf(Map.class);
      @SuppressWarnings("unchecked")
      Map<String, Object> map = (Map<String, Object>) cursor;
      cursor = map.get(key);
    }
    assertThat(cursor).isInstanceOf(Map.class);
    @SuppressWarnings("unchecked")
    Map<String, Object> leaf = (Map<String, Object>) cursor;
    return leaf;
  }

  private static void assertJoltSpecArray(Object spec) {
    assertThat(spec).isInstanceOf(List.class);
    List<?> ops = (List<?>) spec;
    assertThat(ops).isNotEmpty();
    for (Object op : ops) {
      assertThat(op).isInstanceOf(Map.class);
      @SuppressWarnings("unchecked")
      Map<String, Object> entry = (Map<String, Object>) op;
      assertThat(entry.get("operation")).isNotNull();
      assertThat(entry.get("spec")).isNotNull();
    }
  }
}
