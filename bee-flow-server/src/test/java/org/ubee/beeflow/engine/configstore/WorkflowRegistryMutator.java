package org.ubee.beeflow.engine.configstore;

/** Test-only access to package-private {@link WorkflowRegistry#put}. */
public final class WorkflowRegistryMutator {

  private WorkflowRegistryMutator() {}

  public static void put(WorkflowRegistry registry, ActiveWorkflow workflow) {
    registry.put(workflow);
  }
}
