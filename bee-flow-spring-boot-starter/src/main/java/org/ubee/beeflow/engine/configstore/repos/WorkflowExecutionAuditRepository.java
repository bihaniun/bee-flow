package org.ubee.beeflow.engine.configstore.repos;

import org.ubee.beeflow.engine.configstore.entities.WorkflowExecutionAudit;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowExecutionAuditRepository
    extends JpaRepository<WorkflowExecutionAudit, Long> {

  Page<WorkflowExecutionAudit> findAllByOrderByStartedAtDesc(Pageable pageable);

  Page<WorkflowExecutionAudit> findByWorkflowIdOrderByStartedAtDesc(
      String workflowId, Pageable pageable);

  Page<WorkflowExecutionAudit> findByStatusOrderByStartedAtDesc(String status, Pageable pageable);

  Page<WorkflowExecutionAudit> findByWorkflowIdAndStatusOrderByStartedAtDesc(
      String workflowId, String status, Pageable pageable);

  Optional<WorkflowExecutionAudit> findByTransactionId(String transactionId);
}
