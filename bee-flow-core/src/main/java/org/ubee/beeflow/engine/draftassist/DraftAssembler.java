package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministic OpenAPI operation → {@code draft_bundle_v1} templates. Static
 * credentials only; oauth2 schemes are omitted with a warning. Secrets appear
 * only as {@code {{cred:alias}}} placeholders.
 */
public class DraftAssembler {

  static final String OAUTH2_IGNORED_WARNING = "oauth2 security scheme ignored in v1";
  static final String PLACEHOLDER_HOST = "https://placeholder.example";

  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private final ObjectMapper objectMapper;

  public DraftAssembler() {
    this(new ObjectMapper());
  }

  public DraftAssembler(ObjectMapper objectMapper) {
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
  }

  public DraftBundle assemble(
      OperationExtract extract, DraftAssistPrefs prefs, List<String> imfPaths) {
    Objects.requireNonNull(extract, "extract");
    DraftAssistPrefs effectivePrefs = prefs == null ? DraftAssistPrefs.defaults() : prefs;
    List<String> catalogPaths = imfPaths == null ? List.of() : List.copyOf(imfPaths);

    String vendor = vendorOf(extract.path());
    String operationId = operationIdOf(extract);
    String nodeId =
        applyPattern(
            effectivePrefs.nodeIdNamingPattern(),
            Map.of("vendor", vendor, "operationId", operationId));
    String mappingSuffix =
        nodeId.startsWith("task_") ? nodeId.substring("task_".length()) : nodeId;

    StaticScheme staticScheme = firstStaticScheme(extract.securitySchemes());
    boolean oauth2Present = hasOauth2(extract.securitySchemes());
    List<String> warnings = new ArrayList<>();
    if (oauth2Present) {
      warnings.add(OAUTH2_IGNORED_WARNING);
    }

    DraftBundle.Credential credential = null;
    String alias = null;
    if (staticScheme != null) {
      alias =
          applyPattern(
              effectivePrefs.aliasNamingPattern(),
              Map.of("vendor", vendor, "scheme", staticScheme.aliasScheme()));
      credential = credentialDraft(alias, staticScheme);
    }

    String routeYaml = routeYaml(nodeId, extract, staticScheme, alias);
    DraftBundle.Mapping toMapping =
        new DraftBundle.Mapping("to-" + mappingSuffix, "JOLT", toSpec(extract));
    DraftBundle.Mapping fromMapping =
        new DraftBundle.Mapping(
            "from-" + mappingSuffix,
            "JOLT",
            fromSpec(extract, effectivePrefs.errorEnrichedPrefix(), catalogPaths));

    return new DraftBundle(
        DraftBundle.SCHEMA_VERSION,
        warnings,
        nodeId,
        new DraftBundle.Route(nodeId, routeYaml),
        credential,
        toMapping,
        fromMapping,
        new DraftBundle.Validation(requestJsonSchema(extract), List.of()),
        new DraftBundle.Llm(false, null, null));
  }

  private static String vendorOf(String path) {
    if (path == null || path.isBlank()) {
      return "vendor";
    }
    for (String segment : path.split("/")) {
      if (segment.isBlank() || isPathParameter(segment)) {
        continue;
      }
      return segment;
    }
    return "vendor";
  }

  private static boolean isPathParameter(String segment) {
    return segment.startsWith("{") && segment.endsWith("}");
  }

  private static String operationIdOf(OperationExtract extract) {
    if (extract.operationId() != null && !extract.operationId().isBlank()) {
      return extract.operationId().trim();
    }
    String method = extract.method() == null ? "GET" : extract.method().trim().toUpperCase(Locale.ROOT);
    return method + "_" + sanitizePath(extract.path());
  }

  private static String sanitizePath(String path) {
    if (path == null || path.isBlank()) {
      return "root";
    }
    StringBuilder out = new StringBuilder();
    for (String segment : path.split("/")) {
      if (segment.isBlank()) {
        continue;
      }
      String cleaned = segment.replace("{", "").replace("}", "").replaceAll("[^A-Za-z0-9]+", "_");
      if (cleaned.isBlank()) {
        continue;
      }
      if (out.length() > 0) {
        out.append('_');
      }
      out.append(cleaned);
    }
    return out.length() == 0 ? "root" : out.toString();
  }

  private static String applyPattern(String pattern, Map<String, String> values) {
    String result = pattern;
    for (Map.Entry<String, String> entry : values.entrySet()) {
      result = result.replace("{" + entry.getKey() + "}", entry.getValue());
    }
    return result;
  }

  private static StaticScheme firstStaticScheme(List<OperationExtract.SecurityScheme> schemes) {
    for (OperationExtract.SecurityScheme scheme : schemes) {
      StaticScheme parsed = StaticScheme.from(scheme);
      if (parsed != null) {
        return parsed;
      }
    }
    return null;
  }

  private static boolean hasOauth2(List<OperationExtract.SecurityScheme> schemes) {
    for (OperationExtract.SecurityScheme scheme : schemes) {
      if (scheme != null && scheme.type() != null && "oauth2".equalsIgnoreCase(scheme.type().trim())) {
        return true;
      }
    }
    return false;
  }

  private static DraftBundle.Credential credentialDraft(String alias, StaticScheme scheme) {
    Map<String, Object> metadata = new LinkedHashMap<>();
    metadata.put("authScheme", scheme.authScheme());
    if (scheme.in() != null && !scheme.in().isBlank()) {
      metadata.put("in", scheme.in());
    }
    if (scheme.headerName() != null && !scheme.headerName().isBlank()) {
      metadata.put("name", scheme.headerName());
    }
    metadata.put("source", "openapi");
    return new DraftBundle.Credential(alias, metadata, true);
  }

  private static String routeYaml(
      String nodeId, OperationExtract extract, StaticScheme scheme, String alias) {
    String method =
        extract.method() == null || extract.method().isBlank()
            ? "GET"
            : extract.method().trim().toUpperCase(Locale.ROOT);
    String path = extract.path() == null || extract.path().isBlank() ? "/" : extract.path();
    if (!path.startsWith("/")) {
      path = "/" + path;
    }

    StringBuilder yaml = new StringBuilder();
    yaml.append("- route:\n");
    yaml.append("    id: ").append(nodeId).append('\n');
    yaml.append("    from:\n");
    yaml.append("      uri: direct:").append(nodeId).append('\n');
    yaml.append("      steps:\n");
    if (scheme != null && alias != null) {
      yaml.append("        - setHeader:\n");
      yaml.append("            name: ").append(scheme.headerName()).append('\n');
      yaml.append("            constant: \"").append(scheme.headerValue(alias)).append("\"\n");
    }
    yaml.append("        - to:\n");
    yaml.append("            uri: \"")
        .append(PLACEHOLDER_HOST)
        .append(path)
        .append("?bridgeEndpoint=true&httpMethod=")
        .append(method)
        .append("\"\n");
    return yaml.toString();
  }

  private List<Map<String, Object>> toSpec(OperationExtract extract) {
    Map<String, Object> shift = new LinkedHashMap<>();
    Map<String, Object> requestData = new LinkedHashMap<>();
    for (OperationExtract.Parameter parameter : extract.parameters()) {
      if (parameter.name() != null && !parameter.name().isBlank()) {
        requestData.put(parameter.name(), parameter.name());
      }
    }
    JsonNode body = extract.requestBodySchema();
    if (body != null && body.has("properties") && body.get("properties").isObject()) {
      body.get("properties")
          .fieldNames()
          .forEachRemaining(field -> requestData.putIfAbsent(field, field));
    }
    if (requestData.isEmpty()) {
      shift.put("requestData", Map.of("*", "&"));
    } else {
      shift.put("requestData", requestData);
    }
    return List.of(joltOp("shift", shift));
  }

  private List<Map<String, Object>> fromSpec(
      OperationExtract extract, String errorPrefix, List<String> imfPaths) {
    Map<String, Object> shift = new LinkedHashMap<>();
    if (imfPaths.isEmpty()) {
      shift.put("*", "enrichedData.&");
    } else {
      for (String path : imfPaths) {
        if (path == null || path.isBlank()) {
          continue;
        }
        String leaf = leafName(path);
        shift.put(leaf, path);
      }
      if (shift.isEmpty()) {
        shift.put("*", "enrichedData.&");
      }
    }

    if (hasErrorResponse(extract.responses())) {
      putErrorDestinations(shift, errorPrefix);
    }
    return List.of(joltOp("shift", shift));
  }

  private static void putErrorDestinations(Map<String, Object> shift, String errorPrefix) {
    for (String key : List.of("status", "body", "message")) {
      String errorDest = errorPrefix + "." + key;
      Object existing = shift.get(key);
      if (existing == null) {
        shift.put(key, errorDest);
      } else if (existing instanceof List<?> destinations) {
        List<Object> merged = new ArrayList<>(destinations);
        merged.add(errorDest);
        shift.put(key, merged);
      } else {
        shift.put(key, List.of(existing, errorDest));
      }
    }
  }

  private static boolean hasErrorResponse(List<OperationExtract.Response> responses) {
    for (OperationExtract.Response response : responses) {
      if (isErrorStatus(response.status())) {
        return true;
      }
    }
    return false;
  }

  private static boolean isErrorStatus(String status) {
    if (status == null || status.isBlank()) {
      return false;
    }
    String trimmed = status.trim().toLowerCase(Locale.ROOT);
    if ("default".equals(trimmed)) {
      return true;
    }
    if (trimmed.endsWith("xx") && trimmed.length() == 3) {
      char family = trimmed.charAt(0);
      return family == '4' || family == '5';
    }
    try {
      int code = Integer.parseInt(trimmed);
      return code >= 400 && code <= 599;
    } catch (NumberFormatException ex) {
      return false;
    }
  }

  private static String leafName(String path) {
    String normalized = path.startsWith("enrichedData.") ? path.substring("enrichedData.".length()) : path;
    int dot = normalized.lastIndexOf('.');
    return dot < 0 ? normalized : normalized.substring(dot + 1);
  }

  private Map<String, Object> requestJsonSchema(OperationExtract extract) {
    Map<String, Object> schema = new LinkedHashMap<>();
    schema.put("type", "object");
    Map<String, Object> properties = new LinkedHashMap<>();
    Set<String> required = new LinkedHashSet<>();

    for (OperationExtract.Parameter parameter : extract.parameters()) {
      if (parameter.name() == null || parameter.name().isBlank()) {
        continue;
      }
      properties.put(parameter.name(), schemaNode(parameter.schema()));
      if (parameter.required()) {
        required.add(parameter.name());
      }
    }

    JsonNode body = extract.requestBodySchema();
    if (body != null && body.isObject()) {
      JsonNode bodyProps = body.get("properties");
      if (bodyProps != null && bodyProps.isObject()) {
        bodyProps
            .fields()
            .forEachRemaining(
                entry -> properties.putIfAbsent(entry.getKey(), schemaNode(entry.getValue())));
      }
      JsonNode bodyRequired = body.get("required");
      if (bodyRequired != null && bodyRequired.isArray()) {
        for (JsonNode field : bodyRequired) {
          if (field.isTextual() && !field.asText().isBlank()) {
            required.add(field.asText());
          }
        }
      }
    }

    schema.put("properties", properties);
    schema.put("required", List.copyOf(required));
    return schema;
  }

  private Object schemaNode(JsonNode node) {
    if (node == null || node.isNull() || node.isMissingNode()) {
      return Map.of();
    }
    return objectMapper.convertValue(node, MAP_TYPE);
  }

  private static Map<String, Object> joltOp(String operation, Map<String, Object> spec) {
    Map<String, Object> op = new LinkedHashMap<>();
    op.put("operation", operation);
    op.put("spec", spec);
    return op;
  }

  private record StaticScheme(String aliasScheme, String authScheme, String in, String headerName) {

    static StaticScheme from(OperationExtract.SecurityScheme scheme) {
      if (scheme == null || scheme.type() == null) {
        return null;
      }
      String type = scheme.type().trim().toLowerCase(Locale.ROOT);
      if ("apikey".equals(type)) {
        String header =
            scheme.parameterName() == null || scheme.parameterName().isBlank()
                ? "X-API-Key"
                : scheme.parameterName();
        return new StaticScheme("apikey", "apiKey", scheme.in(), header);
      }
      if ("http".equals(type) && scheme.scheme() != null) {
        String httpScheme = scheme.scheme().trim().toLowerCase(Locale.ROOT);
        if ("bearer".equals(httpScheme)) {
          return new StaticScheme("bearer", "bearer", "header", "Authorization");
        }
        if ("basic".equals(httpScheme)) {
          return new StaticScheme("basic", "basic", "header", "Authorization");
        }
      }
      return null;
    }

    String headerValue(String alias) {
      String placeholder = "{{cred:" + alias + "}}";
      return switch (aliasScheme) {
        case "bearer" -> "Bearer " + placeholder;
        case "basic" -> "Basic " + placeholder;
        default -> placeholder;
      };
    }
  }
}
