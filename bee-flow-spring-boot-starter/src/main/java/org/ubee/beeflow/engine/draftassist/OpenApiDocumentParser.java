package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.parser.OpenAPIV3Parser;
import io.swagger.v3.parser.core.models.ParseOptions;
import io.swagger.v3.parser.core.models.SwaggerParseResult;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.ubee.beeflow.engine.draftassist.OperationExtract.Parameter;
import org.ubee.beeflow.engine.draftassist.OperationExtract.Response;
import org.ubee.beeflow.engine.draftassist.OperationExtract.SecurityScheme;

/**
 * Parses OpenAPI 3 JSON into draft-assist DTOs. {@code $ref} values are resolved
 * only when they point inside the same document; remote and file refs are left
 * unresolved and never fetched.
 */
public class OpenApiDocumentParser {

  private static final String LOCAL_REF_PREFIX = "#/";
  private static final String JSON_MEDIA = "application/json";

  private final ObjectMapper objectMapper;
  private final OpenAPIV3Parser swaggerParser;

  public OpenApiDocumentParser() {
    this(new ObjectMapper());
  }

  public OpenApiDocumentParser(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
    this.swaggerParser = new OpenAPIV3Parser();
  }

  public List<OpenApiOperationSummary> listOperations(String openApiJson)
      throws OpenApiParseException {
    return listOpenApi(openApiJson).operations();
  }

  public ListedOpenApi listOpenApi(String openApiJson) throws OpenApiParseException {
    ParsedDocument parsed = parse(openApiJson);
    OpenAPI openApi = parsed.openApi();
    List<OpenApiOperationSummary> summaries = new ArrayList<>();
    if (openApi.getPaths() != null) {
      for (Map.Entry<String, PathItem> pathEntry : openApi.getPaths().entrySet()) {
        PathItem pathItem = resolvePathItem(openApi, pathEntry.getValue());
        if (pathItem == null) {
          continue;
        }
        for (Map.Entry<PathItem.HttpMethod, Operation> opEntry :
            pathItem.readOperationsMap().entrySet()) {
          Operation operation = opEntry.getValue();
          summaries.add(
              new OpenApiOperationSummary(
                  opEntry.getKey().name(),
                  pathEntry.getKey(),
                  operation.getOperationId(),
                  operation.getSummary()));
        }
      }
    }
    return new ListedOpenApi(summaries, parsed.warnings());
  }

  public OperationExtract extract(String openApiJson, String method, String path)
      throws OpenApiParseException {
    OpenAPI openApi = parse(openApiJson).openApi();
    if (method == null || method.isBlank() || path == null || path.isBlank()) {
      throw new OpenApiParseException("method and path are required");
    }
    PathItem pathItem = pathItem(openApi, path);
    if (pathItem == null) {
      throw new OpenApiParseException("Unknown path: " + path);
    }
    PathItem.HttpMethod httpMethod = httpMethod(method);
    Operation operation = pathItem.readOperationsMap().get(httpMethod);
    if (operation == null) {
      throw new OpenApiParseException("Unknown operation: " + method + " " + path);
    }

    return new OperationExtract(
        httpMethod.name(),
        path,
        operation.getOperationId(),
        operation.getSummary(),
        parameters(openApi, pathItem, operation),
        requestBodySchema(openApi, operation.getRequestBody()),
        responses(openApi, operation.getResponses()),
        securitySchemes(openApi, operation));
  }

  private ParsedDocument parse(String openApiJson) throws OpenApiParseException {
    if (openApiJson == null || openApiJson.isBlank()) {
      throw new OpenApiParseException("OpenAPI document is empty");
    }
    try {
      objectMapper.readTree(openApiJson);
    } catch (JsonProcessingException e) {
      throw new OpenApiParseException("Invalid JSON", e);
    }

    ParseOptions options = new ParseOptions();
    options.setResolve(false);
    SwaggerParseResult result = swaggerParser.readContents(openApiJson, null, options);
    OpenAPI openApi = result == null ? null : result.getOpenAPI();
    if (openApi == null) {
      throw new OpenApiParseException(parseFailureMessage(result));
    }
    String version = openApi.getOpenapi();
    if (version == null || !version.startsWith("3.")) {
      throw new OpenApiParseException("Document is not OpenAPI 3.x");
    }
    return new ParsedDocument(openApi, parseWarnings(result));
  }

  private static List<String> parseWarnings(SwaggerParseResult result) {
    if (result == null || result.getMessages() == null || result.getMessages().isEmpty()) {
      return List.of();
    }
    return result.getMessages().stream()
        .filter(message -> message != null && !message.isBlank())
        .toList();
  }

  private static String parseFailureMessage(SwaggerParseResult result) {
    if (result != null && result.getMessages() != null && !result.getMessages().isEmpty()) {
      return String.join("; ", result.getMessages());
    }
    return "Unable to parse OpenAPI document";
  }

  private PathItem pathItem(OpenAPI openApi, String path) {
    if (openApi.getPaths() == null) {
      return null;
    }
    return resolvePathItem(openApi, openApi.getPaths().get(path));
  }

  private PathItem resolvePathItem(OpenAPI openApi, PathItem pathItem) {
    if (pathItem == null) {
      return null;
    }
    String ref = pathItem.get$ref();
    if (!isLocalRef(ref)) {
      return pathItem;
    }
    Components components = openApi.getComponents();
    if (components == null || components.getPathItems() == null) {
      return pathItem;
    }
    PathItem resolved = components.getPathItems().get(localName(ref));
    return resolved == null ? pathItem : resolved;
  }

  private static PathItem.HttpMethod httpMethod(String method) throws OpenApiParseException {
    try {
      return PathItem.HttpMethod.valueOf(method.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException e) {
      throw new OpenApiParseException("Unsupported HTTP method: " + method, e);
    }
  }

  private List<Parameter> parameters(OpenAPI openApi, PathItem pathItem, Operation operation) {
    Map<String, Parameter> merged = new LinkedHashMap<>();
    addParameters(openApi, merged, pathItem.getParameters());
    addParameters(openApi, merged, operation.getParameters());
    return List.copyOf(merged.values());
  }

  private void addParameters(
      OpenAPI openApi,
      Map<String, Parameter> merged,
      List<io.swagger.v3.oas.models.parameters.Parameter> source) {
    if (source == null) {
      return;
    }
    for (io.swagger.v3.oas.models.parameters.Parameter raw : source) {
      io.swagger.v3.oas.models.parameters.Parameter parameter = resolveParameter(openApi, raw);
      if (parameter == null || parameter.getName() == null || parameter.getName().isBlank()) {
        continue;
      }
      String in = parameter.getIn();
      boolean required =
          Boolean.TRUE.equals(parameter.getRequired()) || "path".equalsIgnoreCase(in);
      merged.put(
          (in == null ? "" : in) + ":" + parameter.getName(),
          new Parameter(
              parameter.getName(),
              in,
              required,
              schemaNode(openApi, parameterSchema(parameter), new LinkedHashSet<>())));
    }
  }

  private io.swagger.v3.oas.models.parameters.Parameter resolveParameter(
      OpenAPI openApi, io.swagger.v3.oas.models.parameters.Parameter parameter) {
    if (parameter == null) {
      return null;
    }
    String ref = parameter.get$ref();
    if (!isLocalRef(ref)) {
      return parameter;
    }
    Components components = openApi.getComponents();
    if (components == null || components.getParameters() == null) {
      return parameter;
    }
    io.swagger.v3.oas.models.parameters.Parameter resolved =
        components.getParameters().get(localName(ref));
    return resolved == null ? parameter : resolved;
  }

  private static Schema<?> parameterSchema(io.swagger.v3.oas.models.parameters.Parameter parameter) {
    if (parameter.getSchema() != null) {
      return parameter.getSchema();
    }
    return contentSchema(parameter.getContent());
  }

  private JsonNode requestBodySchema(OpenAPI openApi, RequestBody requestBody) {
    RequestBody resolved = resolveRequestBody(openApi, requestBody);
    if (resolved == null) {
      return null;
    }
    return schemaNode(openApi, contentSchema(resolved.getContent()), new LinkedHashSet<>());
  }

  private RequestBody resolveRequestBody(OpenAPI openApi, RequestBody requestBody) {
    if (requestBody == null) {
      return null;
    }
    String ref = requestBody.get$ref();
    if (!isLocalRef(ref)) {
      return requestBody;
    }
    Components components = openApi.getComponents();
    if (components == null || components.getRequestBodies() == null) {
      return requestBody;
    }
    RequestBody resolved = components.getRequestBodies().get(localName(ref));
    return resolved == null ? requestBody : resolved;
  }

  private List<Response> responses(OpenAPI openApi, ApiResponses apiResponses) {
    if (apiResponses == null || apiResponses.isEmpty()) {
      return List.of();
    }
    List<Response> responses = new ArrayList<>();
    for (Map.Entry<String, ApiResponse> entry : apiResponses.entrySet()) {
      ApiResponse apiResponse = resolveResponse(openApi, entry.getValue());
      if (apiResponse == null) {
        continue;
      }
      responses.add(
          new Response(
              entry.getKey(),
              apiResponse.getDescription(),
              schemaNode(openApi, contentSchema(apiResponse.getContent()), new LinkedHashSet<>())));
    }
    return List.copyOf(responses);
  }

  private ApiResponse resolveResponse(OpenAPI openApi, ApiResponse response) {
    if (response == null) {
      return null;
    }
    String ref = response.get$ref();
    if (!isLocalRef(ref)) {
      return response;
    }
    Components components = openApi.getComponents();
    if (components == null || components.getResponses() == null) {
      return response;
    }
    ApiResponse resolved = components.getResponses().get(localName(ref));
    return resolved == null ? response : resolved;
  }

  private List<SecurityScheme> securitySchemes(OpenAPI openApi, Operation operation) {
    List<SecurityRequirement> requirements = operation.getSecurity();
    if (requirements == null) {
      requirements = openApi.getSecurity();
    }
    if (requirements == null || requirements.isEmpty()) {
      return List.of();
    }
    Components components = openApi.getComponents();
    Map<String, io.swagger.v3.oas.models.security.SecurityScheme> defined =
        components == null || components.getSecuritySchemes() == null
            ? Map.of()
            : components.getSecuritySchemes();

    List<SecurityScheme> schemes = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    for (SecurityRequirement requirement : requirements) {
      if (requirement == null) {
        continue;
      }
      for (String name : requirement.keySet()) {
        if (!seen.add(name)) {
          continue;
        }
        schemes.add(toSecurityScheme(name, resolveSecurityScheme(openApi, defined.get(name))));
      }
    }
    return List.copyOf(schemes);
  }

  private io.swagger.v3.oas.models.security.SecurityScheme resolveSecurityScheme(
      OpenAPI openApi, io.swagger.v3.oas.models.security.SecurityScheme scheme) {
    if (scheme == null) {
      return null;
    }
    String ref = scheme.get$ref();
    if (!isLocalRef(ref)) {
      return scheme;
    }
    Components components = openApi.getComponents();
    if (components == null || components.getSecuritySchemes() == null) {
      return scheme;
    }
    io.swagger.v3.oas.models.security.SecurityScheme resolved =
        components.getSecuritySchemes().get(localName(ref));
    return resolved == null ? scheme : resolved;
  }

  private static SecurityScheme toSecurityScheme(
      String name, io.swagger.v3.oas.models.security.SecurityScheme scheme) {
    if (scheme == null) {
      return new SecurityScheme(name, null, null, null, null);
    }
    String type = scheme.getType() == null ? null : scheme.getType().toString();
    String in = scheme.getIn() == null ? null : scheme.getIn().toString();
    return new SecurityScheme(name, type, scheme.getScheme(), in, scheme.getName());
  }

  private static Schema<?> contentSchema(Content content) {
    if (content == null || content.isEmpty()) {
      return null;
    }
    MediaType json = content.get(JSON_MEDIA);
    if (json != null && json.getSchema() != null) {
      return json.getSchema();
    }
    for (MediaType mediaType : content.values()) {
      if (mediaType != null && mediaType.getSchema() != null) {
        return mediaType.getSchema();
      }
    }
    return null;
  }

  private JsonNode schemaNode(OpenAPI openApi, Schema<?> schema, Set<String> visiting) {
    if (schema == null) {
      return null;
    }
    String ref = schema.get$ref();
    if (isLocalRef(ref)) {
      if (!visiting.add(ref)) {
        return refNode(ref);
      }
      Schema<?> resolved = lookupSchema(openApi, ref);
      JsonNode node =
          resolved == null ? refNode(ref) : schemaNode(openApi, resolved, visiting);
      visiting.remove(ref);
      return node;
    }
    if (ref != null && !ref.isBlank()) {
      return refNode(ref);
    }
    return inlineSchema(openApi, schema, visiting);
  }

  private Schema<?> lookupSchema(OpenAPI openApi, String ref) {
    Components components = openApi.getComponents();
    if (components == null || components.getSchemas() == null) {
      return null;
    }
    return components.getSchemas().get(localName(ref));
  }

  private JsonNode inlineSchema(OpenAPI openApi, Schema<?> schema, Set<String> visiting) {
    ObjectNode node = objectMapper.createObjectNode();
    String type = schema.getType();
    if (type == null && schema.getTypes() != null && schema.getTypes().size() == 1) {
      type = schema.getTypes().iterator().next();
    }
    if (type != null) {
      node.put("type", type);
    } else if (schema.getTypes() != null && !schema.getTypes().isEmpty()) {
      ArrayNode types = node.putArray("type");
      schema.getTypes().forEach(types::add);
    }
    if (schema.getFormat() != null) {
      node.put("format", schema.getFormat());
    }
    if (schema.getDescription() != null) {
      node.put("description", schema.getDescription());
    }
    if (schema.getMinimum() != null) {
      node.put("minimum", schema.getMinimum());
    }
    if (schema.getMaximum() != null) {
      node.put("maximum", schema.getMaximum());
    }
    if (schema.getMinLength() != null) {
      node.put("minLength", schema.getMinLength());
    }
    if (schema.getMaxLength() != null) {
      node.put("maxLength", schema.getMaxLength());
    }
    if (schema.getPattern() != null) {
      node.put("pattern", schema.getPattern());
    }
    if (schema.getRequired() != null && !schema.getRequired().isEmpty()) {
      ArrayNode required = node.putArray("required");
      schema.getRequired().forEach(required::add);
    }
    if (schema.getProperties() != null && !schema.getProperties().isEmpty()) {
      ObjectNode properties = node.putObject("properties");
      schema
          .getProperties()
          .forEach(
              (name, property) ->
                  properties.set(name, schemaNode(openApi, property, visiting)));
    }
    if (schema.getItems() != null) {
      node.set("items", schemaNode(openApi, schema.getItems(), visiting));
    }
    putSchemaList(node, "allOf", schema.getAllOf(), openApi, visiting);
    putSchemaList(node, "anyOf", schema.getAnyOf(), openApi, visiting);
    putSchemaList(node, "oneOf", schema.getOneOf(), openApi, visiting);
    if (schema.getAdditionalProperties() instanceof Schema<?> additional) {
      node.set("additionalProperties", schemaNode(openApi, additional, visiting));
    } else if (schema.getAdditionalProperties() instanceof Boolean allowed) {
      node.put("additionalProperties", allowed);
    }
    if (schema.getEnum() != null && !schema.getEnum().isEmpty()) {
      node.set("enum", objectMapper.valueToTree(schema.getEnum()));
    }
    if (schema.getNullable() != null) {
      node.put("nullable", schema.getNullable());
    }
    return node;
  }

  private void putSchemaList(
      ObjectNode node,
      String field,
      List<?> schemas,
      OpenAPI openApi,
      Set<String> visiting) {
    if (schemas == null || schemas.isEmpty()) {
      return;
    }
    ArrayNode array = node.putArray(field);
    for (Object item : schemas) {
      if (item instanceof Schema<?> schema) {
        array.add(schemaNode(openApi, schema, visiting));
      }
    }
  }

  private ObjectNode refNode(String ref) {
    ObjectNode node = objectMapper.createObjectNode();
    node.put("$ref", ref);
    return node;
  }

  private static boolean isLocalRef(String ref) {
    return ref != null && ref.startsWith(LOCAL_REF_PREFIX);
  }

  public record ListedOpenApi(List<OpenApiOperationSummary> operations, List<String> warnings) {
    public ListedOpenApi {
      operations = operations == null ? List.of() : List.copyOf(operations);
      warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
  }

  private record ParsedDocument(OpenAPI openApi, List<String> warnings) {
    private ParsedDocument {
      warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
  }

  private static String localName(String ref) {
    int slash = ref.lastIndexOf('/');
    String name = slash < 0 ? ref : ref.substring(slash + 1);
    return name.replace("~1", "/").replace("~0", "~");
  }
}
