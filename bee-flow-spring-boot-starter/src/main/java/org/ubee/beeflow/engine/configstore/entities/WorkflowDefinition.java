package org.ubee.beeflow.engine.configstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "workflow_definition")
public class WorkflowDefinition {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "workflow_id", nullable = false, length = 128)
  private String workflowId;

  @Column(name = "version", nullable = false, length = 32)
  private String version;

  @Column(name = "el_chain", nullable = false, columnDefinition = "text")
  private String elChain;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "json_schema", columnDefinition = "jsonb")
  private String jsonSchema;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "ui_model", columnDefinition = "jsonb")
  private String uiModel;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false, length = 16)
  private WorkflowStatus status = WorkflowStatus.PUBLISHED;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected WorkflowDefinition() {}

  public WorkflowDefinition(String workflowId, String version, String elChain) {
    this.workflowId = workflowId;
    this.version = version;
    this.elChain = elChain;
  }

  @PrePersist
  @PreUpdate
  void touch() {
    updatedAt = Instant.now();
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

  public String getElChain() {
    return elChain;
  }

  public void setElChain(String elChain) {
    this.elChain = elChain;
  }

  public String getJsonSchema() {
    return jsonSchema;
  }

  public void setJsonSchema(String jsonSchema) {
    this.jsonSchema = jsonSchema;
  }

  public String getUiModel() {
    return uiModel;
  }

  public void setUiModel(String uiModel) {
    this.uiModel = uiModel;
  }

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public WorkflowStatus getStatus() {
    return status;
  }

  public void setStatus(WorkflowStatus status) {
    this.status = status == null ? WorkflowStatus.PUBLISHED : status;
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
