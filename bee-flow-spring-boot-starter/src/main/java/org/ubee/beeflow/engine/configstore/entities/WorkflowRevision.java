package org.ubee.beeflow.engine.configstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Immutable snapshot of a workflow version for audit history and one-click rollback. */
@Entity
@Table(name = "workflow_revision")
public class WorkflowRevision {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "workflow_id", nullable = false, length = 128)
  private String workflowId;

  @Column(name = "version", nullable = false, length = 32)
  private String version;

  @Column(name = "revision_no", nullable = false)
  private int revisionNo;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 16)
  private WorkflowStatus status;

  @Column(name = "el_chain", nullable = false, columnDefinition = "text")
  private String elChain;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "json_schema", columnDefinition = "jsonb")
  private String jsonSchema;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "ui_model", columnDefinition = "jsonb")
  private String uiModel;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected WorkflowRevision() {}

  public WorkflowRevision(
      String workflowId,
      String version,
      int revisionNo,
      WorkflowStatus status,
      String elChain,
      String jsonSchema,
      String uiModel,
      String updatedBy) {
    this.workflowId = workflowId;
    this.version = version;
    this.revisionNo = revisionNo;
    this.status = status;
    this.elChain = elChain;
    this.jsonSchema = jsonSchema;
    this.uiModel = uiModel;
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

  public String getWorkflowId() {
    return workflowId;
  }

  public String getVersion() {
    return version;
  }

  public int getRevisionNo() {
    return revisionNo;
  }

  public WorkflowStatus getStatus() {
    return status;
  }

  public String getElChain() {
    return elChain;
  }

  public String getJsonSchema() {
    return jsonSchema;
  }

  public String getUiModel() {
    return uiModel;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
