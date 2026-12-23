package org.ubee.beeflow.engine.draftassist;

import java.util.List;
import java.util.Map;

/**
 * Uncommitted outbound integration draft ({@code draft_bundle_v1}). Credential
 * drafts carry alias + auth metadata only; secret values never belong here.
 */
public record DraftBundle(
    String schemaVersion,
    List<String> warnings,
    String suggestedNodeId,
    Route route,
    Credential credential,
    Mapping toMapping,
    Mapping fromMapping,
    Validation validation,
    Llm llm) {

  public static final String SCHEMA_VERSION = "draft_bundle_v1";

  public DraftBundle {
    warnings = warnings == null ? List.of() : List.copyOf(warnings);
  }

  public record Route(String nodeId, String routeYaml) {}

  public record Credential(String alias, Map<String, Object> metadata, boolean placeholderOnly) {
    public Credential {
      metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }
  }

  public record Mapping(String mappingId, String engine, Object spec) {}

  public record Validation(Object requestJsonSchema, List<String> notes) {
    public Validation {
      notes = notes == null ? List.of() : List.copyOf(notes);
    }
  }

  public record Llm(boolean used, String model, String backend) {}
}
