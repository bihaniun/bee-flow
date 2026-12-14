package org.ubee.beeflow.engine.configstore.entities;

/** Publication lifecycle state for a {@link WorkflowDefinition}. */
public enum WorkflowStatus {
  /** Saved for authoring/preview; not loaded into the live execution registry. */
  DRAFT,
  /** Live and eligible for hot-reload when {@code enabled = true}. */
  PUBLISHED
}
