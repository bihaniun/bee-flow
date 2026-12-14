package org.ubee.beeflow.engine.configstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Singleton (key {@value #GLOBAL_KEY}) canonical IMF JSON Schema persisted in PostgreSQL. */
@Entity
@Table(name = "imf_schema_definition")
public class ImfSchemaDefinition {

  public static final String GLOBAL_KEY = "GLOBAL";

  @Id
  @Column(name = "schema_key", nullable = false, length = 64)
  private String schemaKey;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "schema_json", nullable = false, columnDefinition = "jsonb")
  private String schemaJson;

  @Column(name = "description", columnDefinition = "text")
  private String description;

  @Column(name = "revision_no", nullable = false)
  private int revisionNo = 1;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected ImfSchemaDefinition() {}

  public ImfSchemaDefinition(String schemaKey, String schemaJson, String description) {
    this.schemaKey = schemaKey;
    this.schemaJson = schemaJson;
    this.description = description;
  }

  @PrePersist
  @PreUpdate
  void touch() {
    updatedAt = Instant.now();
  }

  public String getSchemaKey() {
    return schemaKey;
  }

  public String getSchemaJson() {
    return schemaJson;
  }

  public void setSchemaJson(String schemaJson) {
    this.schemaJson = schemaJson;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(String description) {
    this.description = description;
  }

  public int getRevisionNo() {
    return revisionNo;
  }

  public void setRevisionNo(int revisionNo) {
    this.revisionNo = revisionNo;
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
