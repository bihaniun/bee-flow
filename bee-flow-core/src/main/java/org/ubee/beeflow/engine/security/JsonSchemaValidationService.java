package org.ubee.beeflow.engine.security;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Validates invoke payloads against a workflow's optional JSON Schema.
 *
 * <p>Schemas are compiled once and cached (or pre-compiled via {@link #compile(String)} at
 * hot-reload time) to avoid per-request parsing overhead.
 *
 * <p>v1 intentionally fail-opens when {@code schemaJson} is null/blank (no validation).
 */
public class JsonSchemaValidationService {

  private static final int MAX_CACHE_ENTRIES = 1024;
  private static final JsonSchemaFactory FACTORY =
      JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7);

  private final ObjectMapper objectMapper;
  private final ConcurrentHashMap<String, JsonSchema> schemaCache = new ConcurrentHashMap<>();

  public JsonSchemaValidationService(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  /**
   * Parses and compiles {@code schemaJson}. Returns {@code null} if {@code schemaJson} is null or
   * blank.
   *
   * @throws SchemaConfigurationException if the schema cannot be parsed or compiled
   */
  public JsonSchema compile(String schemaJson) {
    if (schemaJson == null || schemaJson.isBlank()) {
      return null;
    }
    JsonNode schemaNode;
    try {
      schemaNode = objectMapper.readTree(schemaJson);
    } catch (JsonProcessingException e) {
      throw new SchemaConfigurationException("Invalid workflow JSON Schema", e);
    }
    try {
      return FACTORY.getSchema(schemaNode);
    } catch (RuntimeException e) {
      throw new SchemaConfigurationException("Invalid workflow JSON Schema", e);
    }
  }

  /**
   * Validates {@code payload} against a pre-compiled {@link JsonSchema}. No-op if {@code schema} is
   * null.
   */
  public void validateCompiled(JsonSchema schema, Object payload) {
    if (schema == null) {
      return;
    }
    JsonNode data = objectMapper.valueToTree(payload);
    Set<ValidationMessage> errors = schema.validate(data);
    if (!errors.isEmpty()) {
      String summary =
          errors.stream().map(ValidationMessage::getMessage).collect(Collectors.joining("; "));
      throw new PayloadValidationException("Payload failed JSON Schema validation: " + summary);
    }
  }

  /**
   * Validates {@code payload} against {@code schemaJson}, using an internal compiled-schema cache.
   *
   * <p>If {@code schemaJson} is null or blank, validation is skipped (allow) — intentional for v1.
   *
   * @throws SchemaConfigurationException if the stored schema cannot be parsed or compiled
   * @throws PayloadValidationException if the payload does not satisfy the schema
   */
  public void validate(String schemaJson, Object payload) {
    if (schemaJson == null || schemaJson.isBlank()) {
      return;
    }
    JsonSchema schema = schemaCache.get(schemaJson);
    if (schema == null) {
      schema = compile(schemaJson);
      if (schemaCache.size() >= MAX_CACHE_ENTRIES) {
        schemaCache.clear();
      }
      schemaCache.put(schemaJson, schema);
    }
    validateCompiled(schema, payload);
  }
}
