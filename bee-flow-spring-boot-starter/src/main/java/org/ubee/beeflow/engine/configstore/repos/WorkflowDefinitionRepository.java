package org.ubee.beeflow.engine.configstore.repos;

import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowStatus;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowDefinitionRepository extends JpaRepository<WorkflowDefinition, Long> {

  Optional<WorkflowDefinition> findByWorkflowIdAndVersion(String workflowId, String version);

  List<WorkflowDefinition> findAllByEnabledTrue();

  List<WorkflowDefinition> findAllByEnabledTrueAndStatus(WorkflowStatus status);
}
