package org.ubee.beeflow.engine.draftassist;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.ubee.beeflow.engine.draftassist.DraftAssistPrefs.FewShotExample;
import org.ubee.beeflow.engine.draftassist.entities.DraftAssistSettings;
import org.ubee.beeflow.engine.draftassist.repos.DraftAssistSettingsRepository;

@Service
public class DraftAssistSettingsService {

  private static final TypeReference<List<FewShotExample>> FEW_SHOTS = new TypeReference<>() {};

  private final DraftAssistSettingsRepository repository;
  private final ObjectMapper objectMapper;

  public DraftAssistSettingsService(
      DraftAssistSettingsRepository repository, ObjectMapper objectMapper) {
    this.repository = repository;
    this.objectMapper = objectMapper;
  }

  @Transactional(readOnly = true)
  public DraftAssistPrefs load() {
    return toPrefs(requireRow());
  }

  @Transactional
  public DraftAssistPrefs update(DraftAssistPrefs prefs, String updatedBy) {
    DraftAssistPrefs incoming = prefs == null ? DraftAssistPrefs.defaults() : prefs;
    DraftAssistSettings row = requireRow();
    row.setSystemOverlay(blankToNull(incoming.systemOverlay()));
    row.setPrefsJson(writeJson(new StoredPrefs(
        incoming.errorEnrichedPrefix(),
        incoming.aliasNamingPattern(),
        incoming.nodeIdNamingPattern())));
    row.setFewShotsJson(
        incoming.fewShotExamples().isEmpty() ? null : writeJson(incoming.fewShotExamples()));
    row.setUpdatedBy(updatedBy);
    return toPrefs(repository.saveAndFlush(row));
  }

  private DraftAssistSettings requireRow() {
    return repository
        .findById(DraftAssistSettings.SINGLETON_ID)
        .orElseThrow(() -> new IllegalStateException("draft_assist_settings singleton row is missing"));
  }

  private DraftAssistPrefs toPrefs(DraftAssistSettings row) {
    StoredPrefs stored = readPrefs(row.getPrefsJson());
    return new DraftAssistPrefs(
        stored.errorEnrichedPrefix(),
        stored.aliasNamingPattern(),
        stored.nodeIdNamingPattern(),
        row.getSystemOverlay(),
        readFewShots(row.getFewShotsJson()));
  }

  private StoredPrefs readPrefs(String json) {
    if (json == null || json.isBlank()) {
      return StoredPrefs.empty();
    }
    try {
      StoredPrefs stored = objectMapper.readValue(json, StoredPrefs.class);
      return stored == null ? StoredPrefs.empty() : stored;
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Invalid draft-assist prefs_json", e);
    }
  }

  private List<FewShotExample> readFewShots(String json) {
    if (json == null || json.isBlank()) {
      return List.of();
    }
    try {
      List<FewShotExample> examples = objectMapper.readValue(json, FEW_SHOTS);
      return examples == null ? List.of() : examples;
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Invalid draft-assist few_shots_json", e);
    }
  }

  private String writeJson(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Failed to serialize draft-assist settings", e);
    }
  }

  private static String blankToNull(String value) {
    return value == null || value.isBlank() ? null : value;
  }

  record StoredPrefs(
      String errorEnrichedPrefix, String aliasNamingPattern, String nodeIdNamingPattern) {
    static StoredPrefs empty() {
      return new StoredPrefs(null, null, null);
    }
  }
}
