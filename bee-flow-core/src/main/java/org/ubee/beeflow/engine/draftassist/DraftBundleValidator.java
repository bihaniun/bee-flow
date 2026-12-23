package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Validates a {@link DraftBundle} without throwing on ordinary failure.
 *
 * <p>Secret heuristics (same spirit as admin {@code {{cred:alias}}} authoring rules and
 * log masking of Bearer tokens):
 * <ul>
 *   <li>Literal JWTs matching {@code eyJ} + two or more base64url segments.</li>
 *   <li>{@code Bearer} followed by a value whose remainder after stripping {@code
 *       {{...}}} placeholders is not empty.</li>
 *   <li>{@code apiKey=secret}-style assignments ({@code apiKey}, {@code api_key}, {@code
 *       x-api-key} with {@code =} or {@code :}).</li>
 *   <li>JSON fields named {@code password}, {@code client_secret}, {@code plaintext},
 *       or {@code authorization} with a non-placeholder string value.</li>
 * </ul>
 * A captured value is treated as a placeholder only when, after stripping {@code
 * {{...}}} tokens, the remainder is empty or a scheme prefix such as {@code Bearer }
 * (optional whitespace). Mixed literal secret + placeholder fails.
 * Scanned surfaces: {@code route.routeYaml}, TO/FROM mapping specs, credential
 * metadata, and validation schema/notes. {@code {{cred:alias}}} placeholders are
 * allowed. Warnings on the bundle (including oauth2-ignored messages) are
 * returned and do not fail validation.
 * v1 credential drafts accept {@code apiKey}, HTTP Bearer, and HTTP Basic only;
 * {@code authScheme=oauth2} is rejected. When a credential is present, {@code
 * placeholderOnly} must be true.
 */
public class DraftBundleValidator {

  private static final Set<String> STATIC_AUTH_SCHEMES =
      Set.of("apikey", "bearer", "httpbearer", "basic", "httpbasic");

  private final ObjectMapper objectMapper;

  public DraftBundleValidator() {
    this(new ObjectMapper());
  }

  public DraftBundleValidator(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  public Result validate(DraftBundle bundle) {
    List<String> errors = new ArrayList<>();
    List<String> warnings = new ArrayList<>();
    if (bundle == null) {
      errors.add("draft bundle is required");
      return Result.of(errors, warnings);
    }

    warnings.addAll(bundle.warnings());

    if (isBlank(bundle.schemaVersion())) {
      errors.add("schemaVersion is required");
    } else if (!DraftBundle.SCHEMA_VERSION.equals(bundle.schemaVersion())) {
      errors.add("schemaVersion must be " + DraftBundle.SCHEMA_VERSION);
    }
    if (isBlank(bundle.suggestedNodeId())) {
      errors.add("suggestedNodeId is required");
    }

    if (bundle.route() == null) {
      errors.add("route is required");
    } else {
      if (isBlank(bundle.route().nodeId())) {
        errors.add("route.nodeId is required");
      }
      if (isBlank(bundle.route().routeYaml())) {
        errors.add("route.routeYaml is required");
      } else {
        rejectSecrets("route.routeYaml", bundle.route().routeYaml(), errors);
      }
    }

    validateMapping("toMapping", bundle.toMapping(), errors);
    validateMapping("fromMapping", bundle.fromMapping(), errors);
    validateCredential(bundle.credential(), errors);

    if (bundle.validation() != null) {
      rejectSecrets("validation", stringify(bundle.validation().requestJsonSchema()), errors);
      for (String note : bundle.validation().notes()) {
        rejectSecrets("validation.notes", note, errors);
      }
    }

    return Result.of(errors, warnings);
  }

  private void validateMapping(String field, DraftBundle.Mapping mapping, List<String> errors) {
    if (mapping == null) {
      errors.add(field + " is required");
      return;
    }
    if (isBlank(mapping.mappingId())) {
      errors.add(field + ".mappingId is required");
    }
    rejectSecrets(field + ".spec", stringify(mapping.spec()), errors);
  }

  private void validateCredential(DraftBundle.Credential credential, List<String> errors) {
    if (credential == null) {
      return;
    }
    if (isBlank(credential.alias())) {
      errors.add("credential.alias is required");
    }
    if (!credential.placeholderOnly()) {
      errors.add("credential.placeholderOnly must be true");
    }
    Map<String, Object> metadata = credential.metadata();
    Object schemeValue = metadata.get("authScheme");
    String scheme = schemeValue == null ? "" : String.valueOf(schemeValue);
    if (isBlank(scheme)) {
      errors.add("credential.metadata.authScheme is required");
    } else if (isOauth2(scheme)) {
      errors.add("credential.metadata.authScheme=oauth2 is not supported in v1");
    } else if (!isStaticScheme(scheme)) {
      errors.add(
          "credential.metadata.authScheme must be a v1 static scheme (apiKey, HTTP Bearer, HTTP Basic)");
    }
    for (Map.Entry<String, Object> entry : metadata.entrySet()) {
      rejectSecrets("credential.metadata." + entry.getKey(), stringify(entry.getValue()), errors);
    }
  }

  private void rejectSecrets(String field, String text, List<String> errors) {
    for (DraftSecretScan.Kind kind : DraftSecretScan.find(text)) {
      errors.add(secretError(field, kind));
    }
  }

  private static String secretError(String field, DraftSecretScan.Kind kind) {
    return switch (kind) {
      case JWT -> field + " contains a literal secret (JWT)";
      case BEARER -> field + " contains a literal secret (Bearer token)";
      case API_KEY -> field + " contains a literal secret (apiKey assignment)";
      case JSON_FIELD -> field + " contains a literal secret";
    };
  }

  private String stringify(Object value) {
    if (value == null) {
      return "";
    }
    if (value instanceof String s) {
      return s;
    }
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      return String.valueOf(value);
    }
  }

  private static boolean isOauth2(String scheme) {
    String normalized = normalizeScheme(scheme);
    return normalized.equals("oauth2") || normalized.startsWith("oauth2");
  }

  private static boolean isStaticScheme(String scheme) {
    return STATIC_AUTH_SCHEMES.contains(normalizeScheme(scheme));
  }

  private static String normalizeScheme(String scheme) {
    return scheme.toLowerCase(Locale.ROOT).replaceAll("[\\s_-]", "");
  }

  private static boolean isBlank(String value) {
    return value == null || value.isBlank();
  }

  public record Result(boolean ok, List<String> errors, List<String> warnings) {
    public Result {
      errors = errors == null ? List.of() : List.copyOf(errors);
      warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }

    static Result of(List<String> errors, List<String> warnings) {
      return new Result(errors.isEmpty(), errors, warnings);
    }
  }
}
