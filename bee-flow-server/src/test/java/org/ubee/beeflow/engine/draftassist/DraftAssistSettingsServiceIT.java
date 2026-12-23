package org.ubee.beeflow.engine.draftassist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.ubee.beeflow.engine.draftassist.DraftAssistPrefs.FewShotExample;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
@Transactional
class DraftAssistSettingsServiceIT {

  @Autowired private DraftAssistSettingsService settings;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void defaultRowLoadsWithDefaultPrefs() {
    Integer rows =
        jdbc.queryForObject("SELECT count(*) FROM draft_assist_settings WHERE id = 1", Integer.class);
    assertThat(rows).isEqualTo(1);

    DraftAssistPrefs loaded = settings.load();

    assertThat(loaded.errorEnrichedPrefix())
        .isEqualTo(DraftAssistPrefs.DEFAULT_ERROR_ENRICHED_PREFIX);
    assertThat(loaded.aliasNamingPattern()).isEqualTo(DraftAssistPrefs.DEFAULT_ALIAS_NAMING_PATTERN);
    assertThat(loaded.nodeIdNamingPattern())
        .isEqualTo(DraftAssistPrefs.DEFAULT_NODE_ID_NAMING_PATTERN);
    assertThat(loaded.systemOverlay()).isNull();
    assertThat(loaded.fewShotExamples()).isEmpty();
  }

  @Test
  void updateOverlayAndPrefsRoundTrips() {
    DraftAssistPrefs updated =
        new DraftAssistPrefs(
            "enrichedData.error",
            "{vendor}_{scheme}",
            "call_{vendor}_{operationId}",
            "Prefer IMF catalog paths.",
            List.of(
                new FewShotExample(
                    "create-pet",
                    Map.of("operation", "shift"),
                    Map.of("operation", "default"))));

    settings.update(updated, "admin");
    DraftAssistPrefs loaded = settings.load();

    assertThat(loaded.errorEnrichedPrefix()).isEqualTo("enrichedData.error");
    assertThat(loaded.aliasNamingPattern()).isEqualTo("{vendor}_{scheme}");
    assertThat(loaded.nodeIdNamingPattern()).isEqualTo("call_{vendor}_{operationId}");
    assertThat(loaded.systemOverlay()).isEqualTo("Prefer IMF catalog paths.");
    assertThat(loaded.fewShotExamples()).hasSize(1);
    assertThat(loaded.fewShotExamples().get(0).title()).isEqualTo("create-pet");
    assertThat(jdbc.queryForObject(
            "SELECT system_overlay FROM draft_assist_settings WHERE id = 1", String.class))
        .isEqualTo("Prefer IMF catalog paths.");
    assertThat(jdbc.queryForObject(
            "SELECT updated_by FROM draft_assist_settings WHERE id = 1", String.class))
        .isEqualTo("admin");
  }

  @Test
  void singletonConstraintRejectsSecondRow() {
    assertThrows(
        DataIntegrityViolationException.class,
        () -> jdbc.update("INSERT INTO draft_assist_settings (id) VALUES (2)"));
  }
}
