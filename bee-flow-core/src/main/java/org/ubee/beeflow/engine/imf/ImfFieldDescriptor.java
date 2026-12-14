package org.ubee.beeflow.engine.imf;

import java.util.List;

/** Flattened field metadata extracted from the global IMF JSON Schema. */
public record ImfFieldDescriptor(
    String path, Root root, String type, String description, List<Object> enumValues) {

  public enum Root {
    REQUEST,
    ENRICHED
  }

  public ImfFieldDescriptor {
    enumValues = enumValues == null ? List.of() : List.copyOf(enumValues);
  }

  public boolean isNumeric() {
    return "number".equals(type) || "integer".equals(type);
  }
}
