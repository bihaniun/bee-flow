package org.ubee.beeflow.engine.configstore;

import org.ubee.beeflow.engine.configstore.entities.WorkflowExecutionAudit;
import org.ubee.beeflow.engine.configstore.repos.WorkflowExecutionAuditRepository;
import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import org.ubee.beeflow.engine.observability.LogMaskingConverter;
import org.ubee.beeflow.engine.spi.AuditSink;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Default PostgreSQL-backed {@link AuditSink} that persists workflow execution metadata and
 * step-level audit trails (with secret/PII masking on error messages and step details).
 */
public class JpaAuditSink implements AuditSink {

  private static final Logger log = LoggerFactory.getLogger(JpaAuditSink.class);

  private final WorkflowExecutionAuditRepository repository;
  private final ObjectMapper objectMapper;

  public JpaAuditSink(WorkflowExecutionAuditRepository repository, ObjectMapper objectMapper) {
    this.repository = repository;
    this.objectMapper = objectMapper;
  }

  @Override
  public void record(ImfContext context, boolean success, Throwable error) {
    ImfHeader header = context.getHeader();
    Instant startedAt = header.timestamp() != null ? header.timestamp() : Instant.now();
    Instant finishedAt = Instant.now();
    long durationMs = Math.max(0L, Duration.between(startedAt, finishedAt).toMillis());
    String status = success ? "SUCCESS" : "FAILED";
    String errorMessage = error != null ? LogMaskingConverter.mask(rootMessage(error)) : null;

    List<AuditEntry> maskedTrail =
        context.getAuditTrail().stream()
            .map(
                e ->
                    new AuditEntry(
                        e.nodeId(),
                        e.status(),
                        e.latencyMs(),
                        e.detail() != null ? LogMaskingConverter.mask(e.detail()) : null))
            .toList();

    String trailJson;
    try {
      trailJson = objectMapper.writeValueAsString(maskedTrail);
    } catch (JsonProcessingException e) {
      log.warn("Failed to serialize auditTrail for tx={}: {}", header.transactionId(), e.getMessage());
      trailJson = "[]";
    }

    WorkflowExecutionAudit entity =
        new WorkflowExecutionAudit(
            header.transactionId(),
            header.workflowId(),
            header.workflowVersion(),
            header.callerId(),
            status,
            durationMs,
            startedAt,
            finishedAt,
            errorMessage,
            trailJson);
    repository.save(entity);
  }

  private static String rootMessage(Throwable t) {
    Throwable root = t;
    while (root.getCause() != null && root.getCause() != root) {
      root = root.getCause();
    }
    return root.getMessage() != null ? root.getMessage() : root.getClass().getName();
  }
}
