package org.ubee.beeflow.engine.configstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Immutable snapshot of a global IMF schema revision for audit history and rollback. */
@Entity
@Table(name = "imf_schema_revision")
public class ImfSchemaRevision {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "schema_key", nullable = false, length = 64)
  private String schemaKey;

  @Column(name = "revision_no", nullable = false)
  private int revisionNo;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "schema_json", nullable = false, columnDefinition = "jsonb")
  private String schemaJson;

  @Column(name = "description", columnDefinition = "text")
  private String description;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected ImfSchemaRevision() {}

  public ImfSchemaRevision(
      String schemaKey, int revisionNo, String schemaJson, String description, String updatedBy) {
    this.schemaKey = schemaKey;
    this.revisionNo = revisionNo;
    this.schemaJson = schemaJson;
    this.description = description;
    this.updatedBy = updatedBy;
  }

  @PrePersist
  void onCreate() {
    if (createdAt == null) {
      createdAt = Instant.now();
    }
  }

  public Long getId() {
    return id;
  }

  public String getSchemaKey() {
    return schemaKey;
  }

  public int getRevisionNo() {
    return revisionNo;
  }

  public String getSchemaJson() {
    return schemaJson;
  }

  public String getDescription() {
    return description;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
