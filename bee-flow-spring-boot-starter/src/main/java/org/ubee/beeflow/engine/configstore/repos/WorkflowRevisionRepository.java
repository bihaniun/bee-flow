package org.ubee.beeflow.engine.configstore.repos;

import org.ubee.beeflow.engine.configstore.entities.WorkflowRevision;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowRevisionRepository extends JpaRepository<WorkflowRevision, Long> {

  List<WorkflowRevision> findByWorkflowIdAndVersionOrderByRevisionNoDesc(
      String workflowId, String version);

  Optional<WorkflowRevision> findByWorkflowIdAndVersionAndRevisionNo(
      String workflowId, String version, int revisionNo);

  Optional<WorkflowRevision> findTopByWorkflowIdAndVersionOrderByRevisionNoDesc(
      String workflowId, String version);
}
