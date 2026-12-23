package org.ubee.beeflow.engine.draftassist.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Singleton (id {@value #SINGLETON_ID}) org draft-assist overlay, prefs, and few-shots. */
@Entity
@Table(name = "draft_assist_settings")
public class DraftAssistSettings {

  public static final short SINGLETON_ID = 1;

  @Id
  @Column(name = "id", nullable = false)
  private Short id = SINGLETON_ID;

  @Column(name = "system_overlay", columnDefinition = "text")
  private String systemOverlay;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "prefs_json", nullable = false, columnDefinition = "jsonb")
  private String prefsJson = "{}";

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "few_shots_json", columnDefinition = "jsonb")
  private String fewShotsJson;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected DraftAssistSettings() {}

  public DraftAssistSettings(short id) {
    this.id = id;
  }

  @PrePersist
  @PreUpdate
  void touch() {
    updatedAt = Instant.now();
  }

  public Short getId() {
    return id;
  }

  public String getSystemOverlay() {
    return systemOverlay;
  }

  public void setSystemOverlay(String systemOverlay) {
    this.systemOverlay = systemOverlay;
  }

  public String getPrefsJson() {
    return prefsJson;
  }

  public void setPrefsJson(String prefsJson) {
    this.prefsJson = prefsJson;
  }

  public String getFewShotsJson() {
    return fewShotsJson;
  }

  public void setFewShotsJson(String fewShotsJson) {
    this.fewShotsJson = fewShotsJson;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(String updatedBy) {
    this.updatedBy = updatedBy;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
