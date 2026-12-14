package org.ubee.beeflow.engine.configstore;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** In-memory view of active workflows, kept current by {@link HotReloadService}. */
@Component
public class WorkflowRegistry {

  private final Map<String, ActiveWorkflow> active = new ConcurrentHashMap<>();

  public Optional<ActiveWorkflow> find(String workflowId) {
    return Optional.ofNullable(active.get(workflowId));
  }

  void put(ActiveWorkflow workflow) {
    active.put(workflow.workflowId(), workflow);
  }

  void remove(String workflowId) {
    active.remove(workflowId);
  }
}
