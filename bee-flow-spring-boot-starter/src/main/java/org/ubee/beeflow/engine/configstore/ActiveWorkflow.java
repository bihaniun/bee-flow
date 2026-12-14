package org.ubee.beeflow.engine.configstore;

import com.networknt.schema.JsonSchema;

/**
 * The currently executable version of a workflow; {@code jsonSchema} and {@code compiledSchema} may
 * be null when the workflow has no payload schema.
 */
public record ActiveWorkflow(
    String workflowId,
    String version,
    String chainId,
    String jsonSchema,
    JsonSchema compiledSchema) {

  public ActiveWorkflow(String workflowId, String version, String chainId, String jsonSchema) {
    this(workflowId, version, chainId, jsonSchema, null);
  }
}
