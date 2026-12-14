package org.ubee.beeflow.engine.api;

/** Raised when a workflow id is not present in the active registry. */
public class WorkflowNotFoundException extends RuntimeException {

  public WorkflowNotFoundException(String workflowId) {
    super("Workflow not found: " + workflowId);
  }
}
