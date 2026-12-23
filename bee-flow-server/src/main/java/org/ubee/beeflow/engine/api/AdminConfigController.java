package org.ubee.beeflow.engine.api;

import org.ubee.beeflow.engine.api.AdminDtos.CompileRequest;
import org.ubee.beeflow.engine.api.AdminDtos.CompileResponse;
import org.ubee.beeflow.engine.api.AdminDtos.CredentialSummary;
import org.ubee.beeflow.engine.api.AdminDtos.CredentialUpsertRequest;
import org.ubee.beeflow.engine.api.AdminDtos.DraftAssistSettingsRequest;
import org.ubee.beeflow.engine.api.AdminDtos.DraftAssistSettingsResponse;
import org.ubee.beeflow.engine.api.AdminDtos.DraftFromOpenApiRequest;
import org.ubee.beeflow.engine.api.AdminDtos.ExecutionAuditDetail;
import org.ubee.beeflow.engine.api.AdminDtos.ExecutionAuditPage;
import org.ubee.beeflow.engine.api.AdminDtos.ExtensionsSummary;
import org.ubee.beeflow.engine.api.AdminDtos.ImfFieldDto;
import org.ubee.beeflow.engine.api.AdminDtos.ImfSchemaDetail;
import org.ubee.beeflow.engine.api.AdminDtos.ImfSchemaRevisionSummary;
import org.ubee.beeflow.engine.api.AdminDtos.ImfSchemaUpsertRequest;
import org.ubee.beeflow.engine.api.AdminDtos.MappingDetail;
import org.ubee.beeflow.engine.api.AdminDtos.MappingSummary;
import org.ubee.beeflow.engine.api.AdminDtos.MappingUpsertRequest;
import org.ubee.beeflow.engine.api.AdminDtos.AuthOperationSummary;
import org.ubee.beeflow.engine.api.AdminDtos.OpenApiParseRequest;
import org.ubee.beeflow.engine.api.AdminDtos.OpenApiParseResponse;
import org.ubee.beeflow.engine.api.AdminDtos.RouteDetail;
import org.ubee.beeflow.engine.api.AdminDtos.RouteSummary;
import org.ubee.beeflow.engine.api.AdminDtos.RouteUpsertRequest;
import org.ubee.beeflow.engine.api.AdminDtos.UsedByResponse;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowDetail;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowRevisionSummary;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowSummary;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowUpsertRequest;
import org.ubee.beeflow.engine.draftassist.DraftBundle;
import org.ubee.beeflow.engine.draftassist.OpenApiParseException;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminConfigController {

  private final AdminConfigService adminService;
  private final DraftAssistAdminService draftAssistAdminService;

  public AdminConfigController(
      AdminConfigService adminService, DraftAssistAdminService draftAssistAdminService) {
    this.adminService = adminService;
    this.draftAssistAdminService = draftAssistAdminService;
  }

  @GetMapping(path = "/workflows", produces = MediaType.APPLICATION_JSON_VALUE)
  public List<WorkflowSummary> listWorkflows() {
    return adminService.listWorkflows();
  }

  @GetMapping(
      path = "/workflows/{workflowId}/versions/{version}",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public WorkflowDetail getWorkflow(
      @PathVariable String workflowId, @PathVariable String version) {
    return adminService.getWorkflow(workflowId, version);
  }

  @PutMapping(
      path = "/workflows/{workflowId}/versions/{version}",
      consumes = MediaType.APPLICATION_JSON_VALUE)
  public void upsertWorkflow(
      @PathVariable String workflowId,
      @PathVariable String version,
      @Valid @RequestBody WorkflowUpsertRequest body) {
    adminService.upsertWorkflow(workflowId, version, body);
  }

  @PostMapping(path = "/workflows/{workflowId}/versions/{version}/publish")
  public void publishWorkflow(@PathVariable String workflowId, @PathVariable String version) {
    adminService.publishWorkflow(workflowId, version);
  }

  @GetMapping(
      path = "/workflows/{workflowId}/versions/{version}/revisions",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public List<WorkflowRevisionSummary> listRevisions(
      @PathVariable String workflowId, @PathVariable String version) {
    return adminService.listRevisions(workflowId, version);
  }

  @PostMapping(path = "/workflows/{workflowId}/versions/{version}/rollback/{revisionNo}")
  public void rollbackWorkflow(
      @PathVariable String workflowId,
      @PathVariable String version,
      @PathVariable int revisionNo) {
    adminService.rollbackWorkflow(workflowId, version, revisionNo);
  }

  @PostMapping(
      path = "/workflows/{workflowId}/versions/{version}/compile",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public CompileResponse compile(
      @PathVariable String workflowId,
      @PathVariable String version,
      @RequestBody CompileRequest body) {
    return adminService.compile(body == null ? null : body.uiModel());
  }

  @GetMapping(path = "/routes", produces = MediaType.APPLICATION_JSON_VALUE)
  public List<RouteSummary> listRoutes() {
    return adminService.listRoutes();
  }

  @GetMapping(path = "/routes/{nodeId}", produces = MediaType.APPLICATION_JSON_VALUE)
  public RouteDetail getRoute(@PathVariable String nodeId) {
    return adminService.getRoute(nodeId);
  }

  @PutMapping(path = "/routes/{nodeId}", consumes = MediaType.APPLICATION_JSON_VALUE)
  public void upsertRoute(
      @PathVariable String nodeId, @Valid @RequestBody RouteUpsertRequest body) {
    adminService.upsertRoute(nodeId, body);
  }

  @GetMapping(path = "/auth-operations", produces = MediaType.APPLICATION_JSON_VALUE)
  public List<AuthOperationSummary> listAuthOperations() {
    return adminService.listAuthOperations();
  }

  @GetMapping(path = "/mappings", produces = MediaType.APPLICATION_JSON_VALUE)
  public List<MappingSummary> listMappings() {
    return adminService.listMappings();
  }

  @GetMapping(path = "/mappings/{mappingId}", produces = MediaType.APPLICATION_JSON_VALUE)
  public MappingDetail getMapping(@PathVariable String mappingId) {
    return adminService.getMapping(mappingId);
  }

  @PutMapping(path = "/mappings/{mappingId}", consumes = MediaType.APPLICATION_JSON_VALUE)
  public void upsertMapping(
      @PathVariable String mappingId, @Valid @RequestBody MappingUpsertRequest body) {
    adminService.upsertMapping(mappingId, body);
  }

  @GetMapping(path = "/credentials", produces = MediaType.APPLICATION_JSON_VALUE)
  public List<CredentialSummary> listCredentials() {
    return adminService.listCredentials();
  }

  @GetMapping(
      path = "/credentials/{alias}/used-by",
      produces = MediaType.APPLICATION_JSON_VALUE)
  public UsedByResponse credentialUsedBy(@PathVariable String alias) {
    return adminService.credentialUsedBy(alias);
  }

  @PutMapping(path = "/credentials/{alias}", consumes = MediaType.APPLICATION_JSON_VALUE)
  public void upsertCredential(
      @PathVariable String alias, @Valid @RequestBody CredentialUpsertRequest body) {
    adminService.upsertCredential(alias, body);
  }

  @GetMapping(path = "/executions", produces = MediaType.APPLICATION_JSON_VALUE)
  public ExecutionAuditPage listExecutions(
      @RequestParam(required = false) String workflowId,
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "25") int size) {
    return adminService.listExecutions(workflowId, status, page, size);
  }

  @GetMapping(path = "/executions/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
  public ExecutionAuditDetail getExecution(@PathVariable Long id) {
    return adminService.getExecution(id);
  }

  @GetMapping(path = "/imf-schema", produces = MediaType.APPLICATION_JSON_VALUE)
  public ImfSchemaDetail getImfSchema() {
    return adminService.getImfSchema();
  }

  @PutMapping(path = "/imf-schema", consumes = MediaType.APPLICATION_JSON_VALUE)
  public void upsertImfSchema(@Valid @RequestBody ImfSchemaUpsertRequest body) {
    adminService.upsertImfSchema(body);
  }

  @GetMapping(path = "/imf-schema/paths", produces = MediaType.APPLICATION_JSON_VALUE)
  public List<ImfFieldDto> listImfSchemaPaths() {
    return adminService.listImfSchemaPaths();
  }

  @GetMapping(path = "/imf-schema/revisions", produces = MediaType.APPLICATION_JSON_VALUE)
  public List<ImfSchemaRevisionSummary> listImfSchemaRevisions() {
    return adminService.listImfSchemaRevisions();
  }

  @PostMapping(path = "/imf-schema/rollback/{revisionNo}")
  public void rollbackImfSchema(@PathVariable int revisionNo) {
    adminService.rollbackImfSchema(revisionNo);
  }

  @GetMapping(path = "/extensions", produces = MediaType.APPLICATION_JSON_VALUE)
  public ExtensionsSummary listExtensions() {
    return adminService.listExtensions();
  }

  @PostMapping(
      path = "/integrations/openapi/parse",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public OpenApiParseResponse parseOpenApiFile(@RequestPart("file") MultipartFile file)
      throws OpenApiParseException {
    return draftAssistAdminService.parseFile(file);
  }

  @PostMapping(
      path = "/integrations/openapi/parse",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public OpenApiParseResponse parseOpenApiJson(@RequestBody OpenApiParseRequest body)
      throws OpenApiParseException {
    return draftAssistAdminService.parseJson(body);
  }

  @PostMapping(
      path = "/integrations/draft-from-openapi",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public DraftBundle draftFromOpenApi(@RequestBody DraftFromOpenApiRequest body)
      throws OpenApiParseException {
    return draftAssistAdminService.propose(body);
  }

  @GetMapping(path = "/draft-assist/settings", produces = MediaType.APPLICATION_JSON_VALUE)
  public DraftAssistSettingsResponse getDraftAssistSettings() {
    return draftAssistAdminService.getSettings();
  }

  @PutMapping(
      path = "/draft-assist/settings",
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public DraftAssistSettingsResponse updateDraftAssistSettings(
      @RequestBody DraftAssistSettingsRequest body) {
    return draftAssistAdminService.updateSettings(body);
  }
}
