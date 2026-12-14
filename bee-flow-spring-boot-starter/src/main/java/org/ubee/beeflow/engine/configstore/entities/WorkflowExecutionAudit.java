package org.ubee.beeflow.engine.configstore.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "workflow_execution_audit")
public class WorkflowExecutionAudit {

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  private Long id;

  @Column(name = "transaction_id", nullable = false, length = 128)
  private String transactionId;

  @Column(name = "workflow_id", nullable = false, length = 128)
  private String workflowId;

  @Column(name = "workflow_version", nullable = false, length = 32)
  private String workflowVersion;

  @Column(name = "caller_id", length = 128)
  private String callerId;

  @Column(name = "status", nullable = false, length = 16)
  private String status;

  @Column(name = "duration_ms", nullable = false)
  private long durationMs;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Column(name = "finished_at", nullable = false)
  private Instant finishedAt;

  @Column(name = "error_message", columnDefinition = "text")
  private String errorMessage;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "audit_trail", nullable = false, columnDefinition = "jsonb")
  private String auditTrail;

  protected WorkflowExecutionAudit() {}

  public WorkflowExecutionAudit(
      String transactionId,
      String workflowId,
      String workflowVersion,
      String callerId,
      String status,
      long durationMs,
      Instant startedAt,
      Instant finishedAt,
      String errorMessage,
      String auditTrail) {
    this.transactionId = transactionId;
    this.workflowId = workflowId;
    this.workflowVersion = workflowVersion;
    this.callerId = callerId;
    this.status = status;
    this.durationMs = durationMs;
    this.startedAt = startedAt;
    this.finishedAt = finishedAt;
    this.errorMessage = errorMessage;
    this.auditTrail = auditTrail;
  }

  public Long getId() {
    return id;
  }

  public String getTransactionId() {
    return transactionId;
  }

  public String getWorkflowId() {
    return workflowId;
  }

  public String getWorkflowVersion() {
    return workflowVersion;
  }

  public String getCallerId() {
    return callerId;
  }

  public String getStatus() {
    return status;
  }

  public long getDurationMs() {
    return durationMs;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getFinishedAt() {
    return finishedAt;
  }

  public String getErrorMessage() {
    return errorMessage;
  }

  public String getAuditTrail() {
    return auditTrail;
  }
}
