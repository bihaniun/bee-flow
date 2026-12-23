package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class PromptStackBuilder {

  public record PromptMessages(String system, String user) {}

  private final ObjectMapper objectMapper;

  public PromptStackBuilder() {
    this(new ObjectMapper());
  }

  public PromptStackBuilder(ObjectMapper objectMapper) {
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
  }

  public PromptMessages build(
      String platformSystemPrompt,
      DraftAssistPrefs prefs,
      OperationExtract extract,
      List<String> imfPaths,
      String operatorNotes) {
    if (platformSystemPrompt == null || platformSystemPrompt.isBlank()) {
      throw new IllegalArgumentException("platformSystemPrompt is required");
    }
    Objects.requireNonNull(extract, "extract");

    DraftAssistPrefs effectivePrefs = prefs == null ? DraftAssistPrefs.defaults() : prefs;
    List<String> catalogPaths = imfPaths == null ? List.of() : List.copyOf(imfPaths);

    String system = buildSystem(platformSystemPrompt, effectivePrefs);
    String user = buildUser(extract, catalogPaths, operatorNotes);
    return new PromptMessages(system, user);
  }

  private String buildSystem(String platformSystemPrompt, DraftAssistPrefs prefs) {
    List<String> parts = new ArrayList<>();
    parts.add(platformSystemPrompt.replaceFirst("\\s+$", ""));

    parts.add(
        String.join(
            "\n",
            "errorEnrichedPrefix: " + prefs.errorEnrichedPrefix(),
            "aliasNamingPattern: " + prefs.aliasNamingPattern(),
            "nodeIdNamingPattern: " + prefs.nodeIdNamingPattern()));

    if (prefs.systemOverlay() != null && !prefs.systemOverlay().isBlank()) {
      parts.add("ORG_OVERLAY\n" + prefs.systemOverlay().trim());
    }

    if (!prefs.fewShotExamples().isEmpty()) {
      StringBuilder fewShots = new StringBuilder("FEW_SHOTS");
      for (DraftAssistPrefs.FewShotExample example : prefs.fewShotExamples()) {
        fewShots.append('\n').append(serializeFewShot(example));
      }
      parts.add(fewShots.toString());
    }

    return String.join("\n\n", parts);
  }

  private String serializeFewShot(DraftAssistPrefs.FewShotExample example) {
    try {
      return objectMapper.writeValueAsString(
          new FewShotPayload(example.title(), example.toSpec(), example.fromSpec()));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize few-shot example", e);
    }
  }

  private record FewShotPayload(String title, Object toSpec, Object fromSpec) {}

  private String buildUser(
      OperationExtract extract, List<String> imfPaths, String operatorNotes) {
    String extractJson = writeJson(extract);
    String catalogJson = writeJson(imfPaths);

    StringBuilder user = new StringBuilder();
    appendBlock(user, "OPERATION_EXTRACT", extractJson);
    user.append('\n');
    appendBlock(user, "IMF_CATALOG", catalogJson);

    if (operatorNotes != null && !operatorNotes.isBlank()) {
      user.append('\n');
      appendBlock(user, "OPERATOR_NOTES", operatorNotes);
    }

    return user.toString();
  }

  private static void appendBlock(StringBuilder out, String name, String body) {
    out.append("<<<").append(name).append(">>>\n");
    out.append(body);
    if (!body.isEmpty() && !body.endsWith("\n")) {
      out.append('\n');
    }
    out.append("<<<END_").append(name).append(">>>");
  }

  private String writeJson(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize JSON for prompt", e);
    }
  }
}