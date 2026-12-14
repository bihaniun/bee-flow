package org.ubee.beeflow.engine.imf;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.ubee.beeflow.engine.imf.ImfFieldDescriptor.Root;

/**
 * Parses the global IMF JSON Schema (Draft 7) into a sorted catalog of {@code requestData.*} and
 * {@code enrichedData.*} field descriptors and builds executable sub-schemas for inbound requests
 * and partial enriched patches.
 */
public final class ImfSchemaCatalog {

  private static final ImfSchemaCatalog EMPTY =
      new ImfSchemaCatalog(List.of(), Map.of(), null, null, null, null);

  private final List<ImfFieldDescriptor> fields;
  private final Map<String, ImfFieldDescriptor> byPath;
  private final String requestSubSchemaJson;
  private final String enrichedPatchSubSchemaJson;
  private final ObjectNode rootSchemaCopy;
  private final ObjectMapper objectMapper;

  private ImfSchemaCatalog(
      List<ImfFieldDescriptor> fields,
      Map<String, ImfFieldDescriptor> byPath,
      String requestSubSchemaJson,
      String enrichedPatchSubSchemaJson,
      ObjectNode rootSchemaCopy,
      ObjectMapper objectMapper) {
    this.fields = fields;
    this.byPath = byPath;
    this.requestSubSchemaJson = requestSubSchemaJson;
    this.enrichedPatchSubSchemaJson = enrichedPatchSubSchemaJson;
    this.rootSchemaCopy = rootSchemaCopy;
    this.objectMapper = objectMapper;
  }

  public static ImfSchemaCatalog empty() {
    return EMPTY;
  }

  /**
   * Parses and validates a global IMF JSON Schema.
   *
   * @throws IllegalArgumentException if the schema JSON is invalid, has external/cyclic {@code
   *     $ref}s, or lacks an object root containing {@code requestData} or {@code enrichedData}
   */
  public static ImfSchemaCatalog fromSchemaJson(String schemaJson, ObjectMapper objectMapper) {
    Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    if (schemaJson == null || schemaJson.isBlank()) {
      throw new IllegalArgumentException("IMF schema JSON must not be blank");
    }
    JsonNode root;
    try {
      root = objectMapper.readTree(schemaJson);
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("Invalid IMF schema JSON: " + e.getMessage(), e);
    }
    if (!root.isObject()) {
      throw new IllegalArgumentException("IMF schema root must be a JSON object");
    }
    String rootType = extractType(root);
    if (rootType != null && !"object".equals(rootType)) {
      throw new IllegalArgumentException("IMF schema root type must be 'object', got: " + rootType);
    }
    JsonNode properties = root.get("properties");
    if (properties == null || !properties.isObject()) {
      throw new IllegalArgumentException(
          "IMF schema must define 'properties' with 'requestData' and/or 'enrichedData'");
    }
    JsonNode reqNode = properties.get("requestData");
    JsonNode enrNode = properties.get("enrichedData");
    if (reqNode == null && enrNode == null) {
      throw new IllegalArgumentException(
          "IMF schema properties must contain at least one of 'requestData' or 'enrichedData'");
    }

    List<ImfFieldDescriptor> extracted = new ArrayList<>();
    if (reqNode != null) {
      JsonNode resolvedReq = resolveRef(reqNode, root, new HashSet<>());
      ensureObjectNode("requestData", resolvedReq);
      walkProperties(resolvedReq, root, "requestData", Root.REQUEST, extracted, new HashSet<>());
    }
    if (enrNode != null) {
      JsonNode resolvedEnr = resolveRef(enrNode, root, new HashSet<>());
      ensureObjectNode("enrichedData", resolvedEnr);
      walkProperties(resolvedEnr, root, "enrichedData", Root.ENRICHED, extracted, new HashSet<>());
    }

    extracted.sort(Comparator.comparing(ImfFieldDescriptor::path));
    Map<String, ImfFieldDescriptor> index = new LinkedHashMap<>();
    for (ImfFieldDescriptor d : extracted) {
      index.put(d.path(), d);
    }

    String requestSub =
        reqNode == null ? null : buildStandaloneSubSchema(reqNode, root, false, objectMapper);
    String enrichedPatchSub =
        enrNode == null ? null : buildStandaloneSubSchema(enrNode, root, true, objectMapper);

    return new ImfSchemaCatalog(
        List.copyOf(extracted),
        Collections.unmodifiableMap(index),
        requestSub,
        enrichedPatchSub,
        (ObjectNode) root.deepCopy(),
        objectMapper);
  }

  public List<ImfFieldDescriptor> fields() {
    return fields;
  }

  public Optional<ImfFieldDescriptor> find(String path) {
    if (path == null) {
      return Optional.empty();
    }
    return Optional.ofNullable(byPath.get(path));
  }

  public boolean isEmpty() {
    return fields.isEmpty();
  }

  public Optional<String> requestSubSchemaJson() {
    return Optional.ofNullable(requestSubSchemaJson);
  }

  public Optional<String> enrichedPatchSubSchemaJson() {
    return Optional.ofNullable(enrichedPatchSubSchemaJson);
  }

  /**
   * Generates a standalone Draft-7 JSON Schema for a workflow's inbound {@code requestData} payload
   * reusing the global {@code requestData} property definitions with the specified {@code
   * requiredFields}.
   */
  public String buildWorkflowRequestSchema(List<String> requiredFields) {
    if (rootSchemaCopy == null || rootSchemaCopy.path("properties").get("requestData") == null) {
      throw new IllegalStateException("Global IMF schema does not define requestData");
    }
    JsonNode reqNode = rootSchemaCopy.path("properties").get("requestData");
    JsonNode resolved = resolveRef(reqNode, rootSchemaCopy, new HashSet<>());
    ObjectNode copy = (ObjectNode) resolved.deepCopy();
    copySharedDefs(rootSchemaCopy, copy);
    if (!copy.has("$schema")) {
      copy.put("$schema", "http://json-schema.org/draft-07/schema#");
    }
    copy.remove("required");
    if (requiredFields != null && !requiredFields.isEmpty()) {
      ArrayNode reqArr = objectMapper.createArrayNode();
      for (String f : requiredFields) {
        if (f != null && !f.isBlank()) {
          reqArr.add(f.trim());
        }
      }
      if (!reqArr.isEmpty()) {
        copy.set("required", reqArr);
      }
    }
    try {
      return objectMapper.writeValueAsString(copy);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize workflow request schema", e);
    }
  }

  private static String buildStandaloneSubSchema(
      JsonNode subNode, JsonNode root, boolean stripTopLevelRequired, ObjectMapper mapper) {
    JsonNode resolved = resolveRef(subNode, root, new HashSet<>());
    ObjectNode copy = (ObjectNode) resolved.deepCopy();
    copySharedDefs(root, copy);
    if (!copy.has("$schema")) {
      copy.put("$schema", "http://json-schema.org/draft-07/schema#");
    }
    if (stripTopLevelRequired) {
      copy.remove("required");
    }
    try {
      return mapper.writeValueAsString(copy);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize sub-schema", e);
    }
  }

  private static void copySharedDefs(JsonNode root, ObjectNode target) {
    if (root.has("$defs") && !target.has("$defs")) {
      target.set("$defs", root.get("$defs").deepCopy());
    }
    if (root.has("definitions") && !target.has("definitions")) {
      target.set("definitions", root.get("definitions").deepCopy());
    }
  }

  private static void ensureObjectNode(String name, JsonNode node) {
    String type = extractType(node);
    if (type != null && !"object".equals(type)) {
      throw new IllegalArgumentException(
          "IMF schema '" + name + "' must have type 'object', got: " + type);
    }
  }

  private static void walkProperties(
      JsonNode container,
      JsonNode root,
      String prefix,
      Root rootKind,
      List<ImfFieldDescriptor> out,
      Set<String> activeRefs) {
    JsonNode props = container.get("properties");
    if (props == null || !props.isObject()) {
      return;
    }
    Iterator<Map.Entry<String, JsonNode>> it = props.fields();
    while (it.hasNext()) {
      Map.Entry<String, JsonNode> entry = it.next();
      String key = entry.getKey();
      String fullPath = prefix + "." + key;
      Set<String> branchRefs = new HashSet<>(activeRefs);
      JsonNode fieldNode = resolveRef(entry.getValue(), root, branchRefs);
      String type = extractType(fieldNode);
      if (type == null && fieldNode.has("properties")) {
        type = "object";
      }
      if (type == null) {
        type = "any";
      }
      String description =
          fieldNode.hasNonNull("description") ? fieldNode.get("description").asText() : null;
      List<Object> enumValues = extractEnum(fieldNode);
      out.add(new ImfFieldDescriptor(fullPath, rootKind, type, description, enumValues));
      if ("object".equals(type) && fieldNode.has("properties")) {
        walkProperties(fieldNode, root, fullPath, rootKind, out, branchRefs);
      }
    }
  }

  private static JsonNode resolveRef(JsonNode node, JsonNode root, Set<String> activeRefs) {
    JsonNode current = node;
    while (current != null && current.isObject() && current.has("$ref")) {
      String ref = current.get("$ref").asText("");
      if (!ref.startsWith("#/")) {
        throw new IllegalArgumentException(
            "External or unsupported $ref is not permitted in IMF schema: '" + ref + "'");
      }
      if (!activeRefs.add(ref)) {
        throw new IllegalArgumentException("Cyclic $ref detected in IMF schema: '" + ref + "'");
      }
      String pointer = ref.substring(1); // strip '#'
      JsonNode target = root.at(pointer);
      if (target == null || target.isMissingNode()) {
        throw new IllegalArgumentException("Unresolved $ref in IMF schema: '" + ref + "'");
      }
      current = target;
    }
    return current;
  }

  private static String extractType(JsonNode node) {
    JsonNode typeNode = node.get("type");
    if (typeNode == null || typeNode.isNull()) {
      return null;
    }
    if (typeNode.isTextual()) {
      return typeNode.asText();
    }
    if (typeNode.isArray()) {
      for (JsonNode elem : typeNode) {
        String t = elem.asText();
        if (!"null".equals(t)) {
          return t;
        }
      }
    }
    return null;
  }

  private static List<Object> extractEnum(JsonNode node) {
    JsonNode enumNode = node.get("enum");
    if (enumNode == null || !enumNode.isArray()) {
      return List.of();
    }
    List<Object> values = new ArrayList<>();
    for (JsonNode item : enumNode) {
      if (item.isTextual()) {
        values.add(item.asText());
      } else if (item.isIntegralNumber()) {
        values.add(item.numberValue());
      } else if (item.isFloatingPointNumber()) {
        values.add(item.decimalValue());
      } else if (item.isBoolean()) {
        values.add(item.booleanValue());
      }
    }
    return values;
  }
}
