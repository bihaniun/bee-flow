package org.ubee.beeflow.engine.camel.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;

/** Serialize/parse {@link OutboundAuthConfig} for the {@code auth_config} JSON column. */
public final class AuthConfigJson {

  private AuthConfigJson() {}

  public static OutboundAuthConfig parse(String json, ObjectMapper mapper) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return mapper.readValue(json, OutboundAuthConfig.class);
    } catch (Exception e) {
      throw new IllegalArgumentException("Invalid auth_config JSON", e);
    }
  }

  public static String write(OutboundAuthConfig config, ObjectMapper mapper) {
    if (config == null) {
      return null;
    }
    try {
      return mapper.writeValueAsString(config);
    } catch (Exception e) {
      throw new IllegalStateException("Failed to serialize auth_config", e);
    }
  }
}
