package org.ubee.beeflow.engine.api;

import org.ubee.beeflow.engine.auth.AuthType;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.configstore.entities.MappingDirection;
import org.ubee.beeflow.engine.configstore.entities.WorkflowStatus;
import org.ubee.beeflow.engine.draftassist.DraftAssistPrefs.FewShotExample;
import org.ubee.beeflow.engine.draftassist.OpenApiOperationSummary;
import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Instant;
import java.util.List;

/** Admin API request/response records (no credential secrets). */
public final class AdminDtos {

  private AdminDtos() {}

  public record WorkflowUpsertRequest(
      String elChain,
      String jsonSchema,
      Boolean enabled,
      WorkflowUiModel uiModel,
      WorkflowStatus status) {}

  public record RouteUpsertRequest(
      @NotBlank(message = "routeYaml must not be blank") String routeYaml,
      Boolean enabled,
      OutboundAuthConfig authConfig) {}

  public record MappingUpsertRequest(
      @NotNull(message = "direction must not be null") MappingDirection direction,
      @NotBlank(message = "engine must not be blank") String engine,
      @NotBlank(message = "spec must not be blank") String spec) {}

  public record CredentialUpsertRequest(
      @NotBlank(message = "plaintext must not be blank") String plaintext, String metadata) {}

  public record WorkflowSummary(
      String workflowId,
      String version,
      boolean enabled,
      WorkflowStatus status,
      String updatedBy,
      Instant updatedAt) {}

  public record WorkflowDetail(
      String workflowId,
      String version,
      String elChain,
      String jsonSchema,
      String uiModel,
      boolean enabled,
      WorkflowStatus status,
      String updatedBy,
      Instant updatedAt) {}

  public record WorkflowRevisionSummary(
      int revisionNo,
      WorkflowStatus status,
      String elChain,
      String updatedBy,
      Instant createdAt) {}

  public record RouteSummary(
      String nodeId, boolean enabled, Instant updatedAt, AuthType authType) {}

  public record RouteDetail(
      String nodeId,
      String routeYaml,
      boolean enabled,
      Instant updatedAt,
      OutboundAuthConfig authConfig) {}

  public record AuthOperationSummary(
      String nodeId, AuthType authType, String credentialAlias) {}

  public record MappingSummary(
      String mappingId, MappingDirection direction, String engine, Instant updatedAt) {}

  public record MappingDetail(
      String mappingId,
      MappingDirection direction,
      String engine,
      String spec,
      Instant updatedAt) {}

  public record CredentialSummary(
      String alias, String metadata, Instant updatedAt, List<String> usedBy) {}

  public record CompileRequest(WorkflowUiModel uiModel) {}

  public record CompileResponse(String elChain, List<String> errors) {}

  public record UsedByResponse(String alias, List<String> nodeIds) {}

  public record ExecutionAuditSummary(
      Long id,
      String transactionId,
      String workflowId,
      String workflowVersion,
      String callerId,
      String status,
      long durationMs,
      Instant startedAt,
      Instant finishedAt,
      String errorMessage) {}

  public record ExecutionAuditDetail(
      Long id,
      String transactionId,
      String workflowId,
      String workflowVersion,
      String callerId,
      String status,
      long durationMs,
      Instant startedAt,
      Instant finishedAt,
      String errorMessage,
      List<AuditEntry> auditTrail) {}

  public record ExecutionAuditPage(
      List<ExecutionAuditSummary> items,
      int page,
      int size,
      long totalElements,
      int totalPages) {}

  public record ImfSchemaUpsertRequest(
      @NotBlank(message = "schemaJson must not be blank") String schemaJson, String description) {}

  public record ImfSchemaDetail(
      boolean configured,
      String schemaJson,
      String description,
      int revisionNo,
      String updatedBy,
      Instant updatedAt) {}

  public record ImfSchemaRevisionSummary(
      int revisionNo, String description, String updatedBy, Instant createdAt) {}

  public record ImfFieldDto(
      String path, String root, String type, String description, List<Object> enumValues) {}

  public record ExtensionsSummary(
      List<String> mappingEngines,
      List<String> javaTransformers,
      List<String> javaPredicates) {}

  public record OpenApiParseRequest(String url, String spec) {}

  public record OpenApiParseResponse(
      List<OpenApiOperationSummary> operations, List<String> warnings) {
    public OpenApiParseResponse {
      operations = operations == null ? List.of() : List.copyOf(operations);
      warnings = warnings == null ? List.of() : List.copyOf(warnings);
    }
  }

  public record DraftFromOpenApiRequest(
      String spec, String url, String method, String path, String operationId, String instructions) {}

  public record DraftAssistSettingsRequest(
      String errorEnrichedPrefix,
      String aliasNamingPattern,
      String nodeIdNamingPattern,
      String systemOverlay,
      List<FewShotExample> fewShotExamples,
      String platformPrompt) {}

  public record DraftAssistSettingsResponse(
      String errorEnrichedPrefix,
      String aliasNamingPattern,
      String nodeIdNamingPattern,
      String systemOverlay,
      List<FewShotExample> fewShotExamples,
      String platformPrompt) {
    public DraftAssistSettingsResponse {
      fewShotExamples = fewShotExamples == null ? List.of() : List.copyOf(fewShotExamples);
    }
  }
}
