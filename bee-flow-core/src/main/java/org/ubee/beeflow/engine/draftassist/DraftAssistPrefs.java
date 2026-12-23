package org.ubee.beeflow.engine.draftassist;

import java.util.List;

/** Structured org prefs for OpenAPI draft assist. Optional overlay and few-shots may be absent. */
public record DraftAssistPrefs(
    String errorEnrichedPrefix,
    String aliasNamingPattern,
    String nodeIdNamingPattern,
    String systemOverlay,
    List<FewShotExample> fewShotExamples) {

  public static final String DEFAULT_ERROR_ENRICHED_PREFIX = "enrichedData.lastError";
  public static final String DEFAULT_ALIAS_NAMING_PATTERN = "{vendor}-{scheme}";
  public static final String DEFAULT_NODE_ID_NAMING_PATTERN = "task_{vendor}_{operationId}";

  public DraftAssistPrefs {
    if (errorEnrichedPrefix == null || errorEnrichedPrefix.isBlank()) {
      errorEnrichedPrefix = DEFAULT_ERROR_ENRICHED_PREFIX;
    }
    if (aliasNamingPattern == null || aliasNamingPattern.isBlank()) {
      aliasNamingPattern = DEFAULT_ALIAS_NAMING_PATTERN;
    }
    if (nodeIdNamingPattern == null || nodeIdNamingPattern.isBlank()) {
      nodeIdNamingPattern = DEFAULT_NODE_ID_NAMING_PATTERN;
    }
    fewShotExamples = fewShotExamples == null ? List.of() : List.copyOf(fewShotExamples);
  }

  public static DraftAssistPrefs defaults() {
    return new DraftAssistPrefs(null, null, null, null, null);
  }

  public record FewShotExample(String title, Object toSpec, Object fromSpec) {}
}
