package org.ubee.beeflow.engine.draftassist;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DraftBundleValidatorTest {

  private static final String SAMPLE_JWT =
      "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.e30.signature";

  private final DraftBundleValidator validator = new DraftBundleValidator();

  @Test
  void validMinimalBundlePasses() {
    DraftBundleValidator.Result result = validator.validate(minimalBundle());

    assertThat(result.ok()).isTrue();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void rejectsLiteralBearerJwtInRouteYaml() {
    DraftBundle bundle =
        withRouteYaml(
            "steps:\n  - setHeader:\n      name: Authorization\n      constant: \"Authorization: Bearer "
                + SAMPLE_JWT
                + "\"\n");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
    assertThat(String.join(" ", result.errors()).toLowerCase()).contains("secret");
  }

  @Test
  void rejectsApiKeySecretAssignmentInRouteYaml() {
    DraftBundle bundle = withRouteYaml("headers:\n  apiKey=secret\n");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void rejectsLiteralBearerJwtInMappingSpec() {
    DraftBundle bundle =
        withToMappingSpec(
            List.of(Map.of("operation", "default", "spec", Map.of("token", "Bearer " + SAMPLE_JWT))));

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void rejectsApiKeySecretAssignmentInFromMappingSpec() {
    DraftBundle bundle =
        withFromMappingSpec(List.of(Map.of("operation", "default", "spec", Map.of("q", "apiKey=secret"))));

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void allowsCredPlaceholdersInRouteYaml() {
    DraftBundle bundle =
        withRouteYaml(
            "steps:\n  - setHeader:\n      name: Authorization\n      simple: \"Bearer {{cred:acme-api-key}}\"\n");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isTrue();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void allowsBearerPlaceholderWithTrailingSpace() {
    DraftBundle bundle =
        withRouteYaml(
            "steps:\n  - setHeader:\n      name: Authorization\n      simple: \"Bearer {{cred:acme-api-key}} \"\n");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isTrue();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void rejectsBearerPlaceholderSuffixedWithLiteralSecret() {
    DraftBundle bundle =
        withRouteYaml(
            "steps:\n  - setHeader:\n      name: Authorization\n      simple: \"Bearer {{cred:acme-api-key}}hunter2\"\n");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void rejectsBearerPlaceholderFollowedByLiteralSecret() {
    DraftBundle bundle =
        withRouteYaml(
            "steps:\n  - setHeader:\n      name: Authorization\n      simple: \"Bearer {{cred:acme-api-key}} hunter2\"\n");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void rejectsMixedLiteralSecretAndPlaceholderApiKeyAssignment() {
    DraftBundle bundle = withRouteYaml("headers:\n  apiKey=secret{{cred:acme}}\n");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void rejectsMixedLiteralSecretAndPlaceholderPasswordJson() {
    DraftBundle bundle =
        withToMappingSpec(
            List.of(
                Map.of(
                    "operation",
                    "default",
                    "spec",
                    Map.of("password", "hunter2 {{cred:x}}"))));

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void wrongSchemaVersionFails() {
    DraftBundle bundle = copy(minimalBundle(), "draft_bundle_v0", "task_acme_getBalance");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).anyMatch(e -> e.toLowerCase().contains("schemaversion"));
  }

  @Test
  void nullCredentialIsAllowed() {
    DraftBundle base = minimalBundle();
    DraftBundle bundle =
        new DraftBundle(
            base.schemaVersion(),
            List.of("oauth2 security scheme ignored in v1"),
            base.suggestedNodeId(),
            base.route(),
            null,
            base.toMapping(),
            base.fromMapping(),
            base.validation(),
            base.llm());

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isTrue();
    assertThat(result.errors()).isEmpty();
  }

  @Test
  void missingSchemaVersionFails() {
    DraftBundle bundle = copy(minimalBundle(), null, "task_acme_getBalance");

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).anyMatch(e -> e.toLowerCase().contains("schemaversion"));
  }

  @Test
  void missingSuggestedNodeIdFails() {
    DraftBundle bundle = copy(minimalBundle(), "draft_bundle_v1", null);

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).anyMatch(e -> e.toLowerCase().contains("suggestednodeid"));
  }

  @Test
  void oauth2WarningAloneDoesNotFail() {
    DraftBundle base = minimalBundle();
    DraftBundle bundle =
        new DraftBundle(
            base.schemaVersion(),
            List.of("oauth2 security scheme ignored in v1"),
            base.suggestedNodeId(),
            base.route(),
            base.credential(),
            base.toMapping(),
            base.fromMapping(),
            base.validation(),
            base.llm());

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isTrue();
    assertThat(result.errors()).isEmpty();
    assertThat(result.warnings()).contains("oauth2 security scheme ignored in v1");
  }

  @Test
  void rejectsOauth2AuthSchemeOnCredentialDraft() {
    DraftBundle base = minimalBundle();
    DraftBundle bundle =
        new DraftBundle(
            base.schemaVersion(),
            base.warnings(),
            base.suggestedNodeId(),
            base.route(),
            new DraftBundle.Credential(
                "acme-oauth",
                Map.of("authScheme", "oauth2", "source", "openapi"),
                true),
            base.toMapping(),
            base.fromMapping(),
            base.validation(),
            base.llm());

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).anyMatch(e -> e.toLowerCase().contains("oauth2"));
  }

  @Test
  void rejectsCredentialWhenPlaceholderOnlyIsFalse() {
    DraftBundle base = minimalBundle();
    DraftBundle bundle =
        new DraftBundle(
            base.schemaVersion(),
            base.warnings(),
            base.suggestedNodeId(),
            base.route(),
            new DraftBundle.Credential(
                "acme-api-key",
                Map.of("authScheme", "apiKey", "in", "header", "name", "X-API-Key"),
                false),
            base.toMapping(),
            base.fromMapping(),
            base.validation(),
            base.llm());

    DraftBundleValidator.Result result = validator.validate(bundle);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).anyMatch(e -> e.toLowerCase().contains("placeholderonly"));
  }

  @Test
  void acceptsHttpBearerAndHttpBasicSchemes() {
    DraftBundle bearer = withAuthScheme("bearer");
    DraftBundle basic = withAuthScheme("basic");

    assertThat(validator.validate(bearer).ok()).isTrue();
    assertThat(validator.validate(basic).ok()).isTrue();
  }

  @Test
  void doesNotThrowOnOrdinaryValidationFailure() {
    DraftBundleValidator.Result result = validator.validate(null);

    assertThat(result.ok()).isFalse();
    assertThat(result.errors()).isNotEmpty();
  }

  @Test
  void prefsExposeBindingDefaults() {
    DraftAssistPrefs prefs = DraftAssistPrefs.defaults();

    assertThat(prefs.errorEnrichedPrefix()).isEqualTo("enrichedData.lastError");
    assertThat(prefs.aliasNamingPattern()).isEqualTo("{vendor}-{scheme}");
    assertThat(prefs.nodeIdNamingPattern()).isEqualTo("task_{vendor}_{operationId}");
    assertThat(prefs.systemOverlay()).isNull();
    assertThat(prefs.fewShotExamples()).isEmpty();
  }

  private static DraftBundle minimalBundle() {
    return new DraftBundle(
        "draft_bundle_v1",
        List.of(),
        "task_acme_getBalance",
        new DraftBundle.Route(
            "task_acme_getBalance",
            """
            - route:
                from:
                  uri: direct:task_acme_getBalance
                steps:
                  - setHeader:
                      name: X-API-Key
                      simple: "{{cred:acme-api-key}}"
            """),
        new DraftBundle.Credential(
            "acme-api-key",
            Map.of(
                "authScheme", "apiKey",
                "in", "header",
                "name", "X-API-Key",
                "source", "openapi"),
            true),
        new DraftBundle.Mapping("to-acme-getBalance", "JOLT", List.of()),
        new DraftBundle.Mapping("from-acme-getBalance", "JOLT", List.of()),
        new DraftBundle.Validation(Map.of(), List.of()),
        new DraftBundle.Llm(true, "qwen2.5-coder:7b", "ollama"));
  }

  private static DraftBundle copy(DraftBundle base, String schemaVersion, String suggestedNodeId) {
    return new DraftBundle(
        schemaVersion,
        base.warnings(),
        suggestedNodeId,
        base.route(),
        base.credential(),
        base.toMapping(),
        base.fromMapping(),
        base.validation(),
        base.llm());
  }

  private static DraftBundle withRouteYaml(String routeYaml) {
    DraftBundle base = minimalBundle();
    return new DraftBundle(
        base.schemaVersion(),
        base.warnings(),
        base.suggestedNodeId(),
        new DraftBundle.Route(base.route().nodeId(), routeYaml),
        base.credential(),
        base.toMapping(),
        base.fromMapping(),
        base.validation(),
        base.llm());
  }

  private static DraftBundle withToMappingSpec(Object spec) {
    DraftBundle base = minimalBundle();
    return new DraftBundle(
        base.schemaVersion(),
        base.warnings(),
        base.suggestedNodeId(),
        base.route(),
        base.credential(),
        new DraftBundle.Mapping(base.toMapping().mappingId(), base.toMapping().engine(), spec),
        base.fromMapping(),
        base.validation(),
        base.llm());
  }

  private static DraftBundle withFromMappingSpec(Object spec) {
    DraftBundle base = minimalBundle();
    return new DraftBundle(
        base.schemaVersion(),
        base.warnings(),
        base.suggestedNodeId(),
        base.route(),
        base.credential(),
        base.toMapping(),
        new DraftBundle.Mapping(base.fromMapping().mappingId(), base.fromMapping().engine(), spec),
        base.validation(),
        base.llm());
  }

  private static DraftBundle withAuthScheme(String authScheme) {
    DraftBundle base = minimalBundle();
    return new DraftBundle(
        base.schemaVersion(),
        base.warnings(),
        base.suggestedNodeId(),
        base.route(),
        new DraftBundle.Credential(
            "acme-static",
            Map.of("authScheme", authScheme, "source", "openapi"),
            true),
        base.toMapping(),
        base.fromMapping(),
        base.validation(),
        base.llm());
  }
}
