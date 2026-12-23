package org.ubee.beeflow.engine.draftassist;

/** List-operations DTO: method, path, operationId, and summary. */
public record OpenApiOperationSummary(
    String method, String path, String operationId, String summary) {}
