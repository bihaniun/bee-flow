package org.ubee.beeflow.engine.camel.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;

/** Parses vault plaintext as JSON object or legacy raw secret string. */
public final class VaultSecretJson {

  private VaultSecretJson() {}

  public static String requireToken(String decrypted, ObjectMapper mapper) {
    if (decrypted == null || decrypted.isBlank()) {
      throw new IllegalArgumentException("vault secret must not be blank");
    }
    String trimmed = decrypted.trim();
    if (trimmed.startsWith("{")) {
      JsonNode node = parseObject(trimmed, mapper);
      return requireField(node, "token");
    }
    return trimmed;
  }

  public static JsonNode parseObject(String decrypted, ObjectMapper mapper) {
    try {
      JsonNode node = mapper.readTree(decrypted);
      if (node == null || !node.isObject()) {
        throw new IllegalArgumentException("vault secret must be a JSON object");
      }
      return node;
    } catch (IOException e) {
      throw new IllegalArgumentException("Invalid vault secret JSON", e);
    }
  }

  public static JsonNode parseObjectOrNull(String decrypted, ObjectMapper mapper) {
    if (decrypted == null || decrypted.isBlank()) {
      return null;
    }
    String trimmed = decrypted.trim();
    if (!trimmed.startsWith("{")) {
      return null;
    }
    return parseObject(trimmed, mapper);
  }

  public static String requireField(JsonNode node, String field) {
    if (node == null || !node.hasNonNull(field)) {
      throw new IllegalArgumentException("vault secret missing required field: " + field);
    }
    String value = node.get(field).asText();
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException("vault secret field blank: " + field);
    }
    return value;
  }
}
