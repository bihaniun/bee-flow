package org.ubee.beeflow.engine.api;

import org.ubee.beeflow.engine.api.AdminDtos.CompileResponse;
import org.ubee.beeflow.engine.api.AdminDtos.CredentialSummary;
import org.ubee.beeflow.engine.api.AdminDtos.CredentialUpsertRequest;
import org.ubee.beeflow.engine.api.AdminDtos.ExecutionAuditDetail;
import org.ubee.beeflow.engine.api.AdminDtos.ExecutionAuditPage;
import org.ubee.beeflow.engine.api.AdminDtos.ExecutionAuditSummary;
import org.ubee.beeflow.engine.api.AdminDtos.ExtensionsSummary;
import org.ubee.beeflow.engine.api.AdminDtos.ImfFieldDto;
import org.ubee.beeflow.engine.api.AdminDtos.ImfSchemaDetail;
import org.ubee.beeflow.engine.api.AdminDtos.ImfSchemaRevisionSummary;
import org.ubee.beeflow.engine.api.AdminDtos.ImfSchemaUpsertRequest;
import org.ubee.beeflow.engine.api.AdminDtos.MappingDetail;
import org.ubee.beeflow.engine.api.AdminDtos.MappingSummary;
import org.ubee.beeflow.engine.api.AdminDtos.MappingUpsertRequest;
import org.ubee.beeflow.engine.api.AdminDtos.AuthOperationSummary;
import org.ubee.beeflow.engine.api.AdminDtos.RouteDetail;
import org.ubee.beeflow.engine.api.AdminDtos.RouteSummary;
import org.ubee.beeflow.engine.api.AdminDtos.RouteUpsertRequest;
import org.ubee.beeflow.engine.auth.AuthType;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.camel.auth.AuthConfigJson;
import org.ubee.beeflow.engine.api.AdminDtos.UsedByResponse;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowDetail;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowRevisionSummary;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowSummary;
import org.ubee.beeflow.engine.api.AdminDtos.WorkflowUpsertRequest;
import org.ubee.beeflow.engine.camel.route.DbCamelRouteLoader;
import org.ubee.beeflow.engine.camel.transform.MappingService;
import org.ubee.beeflow.engine.configstore.ConfigReloadNotifier;
import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.ImfSchemaRegistry;
import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.entities.ImfSchemaDefinition;
import org.ubee.beeflow.engine.configstore.entities.ImfSchemaRevision;
import org.ubee.beeflow.engine.configstore.entities.MappingDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowExecutionAudit;
import org.ubee.beeflow.engine.configstore.entities.WorkflowRevision;
import org.ubee.beeflow.engine.configstore.entities.WorkflowStatus;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.configstore.repos.ImfSchemaDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ImfSchemaRevisionRepository;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowExecutionAuditRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowRevisionRepository;
import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.imf.ImfSchemaCatalog;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowElCompiler;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiModel;
import org.ubee.beeflow.engine.orchestration.workflow.WorkflowUiValidator;
import org.ubee.beeflow.engine.security.JsonSchemaValidationService;
import org.ubee.beeflow.engine.security.PayloadValidationException;
import org.ubee.beeflow.engine.security.SchemaConfigurationException;
import org.ubee.beeflow.engine.spi.ImfPredicate;
import org.ubee.beeflow.engine.spi.ImfTransformer;
import org.ubee.beeflow.engine.spi.SecretProvider;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yomahub.liteflow.builder.el.LiteFlowChainELBuilder;
import com.yomahub.liteflow.common.entity.ValidationResp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Config-plane service with validate-before-save semantics, draft/publish lifecycle, revision
 * snapshots & rollback, local hot-reload, and multi-replica Redis reload notifications.
 */
@Service
public class AdminConfigService {

  private static final Pattern CRED_REF_PATTERN = Pattern.compile("\\{\\{cred:([^}]+)\\}\\}");
  private static final TypeReference<List<AuditEntry>> AUDIT_TRAIL_TYPE = new TypeReference<>() {};

  private final WorkflowDefinitionRepository workflows;
  private final WorkflowRevisionRepository revisions;
  private final CamelRouteDefinitionRepository routes;
  private final MappingDefinitionRepository mappings;
  private final ExternalCredentialRepository credentials;
  private final WorkflowExecutionAuditRepository executions;
  private final ImfSchemaDefinitionRepository imfSchemas;
  private final ImfSchemaRevisionRepository imfSchemaRevisions;
  private final ImfSchemaRegistry imfSchemaRegistry;
  private final SecretProvider secretProvider;
  private final DbCamelRouteLoader routeLoader;
  private final MappingService mappingService;
  private final JsonSchemaValidationService schemaValidationService;
  private final HotReloadService hotReload;
  private final ConfigReloadNotifier reloadNotifier;
  private final WorkflowElCompiler elCompiler;
  private final WorkflowUiValidator uiValidator;
  private final ObjectMapper objectMapper;
  private final Map<String, ImfTransformer> javaTransformers;
  private final Map<String, ImfPredicate> javaPredicates;
  private final OutboundTokenStore outboundTokenStore;

  public AdminConfigService(
      WorkflowDefinitionRepository workflows,
      WorkflowRevisionRepository revisions,
      CamelRouteDefinitionRepository routes,
      MappingDefinitionRepository mappings,
      ExternalCredentialRepository credentials,
      WorkflowExecutionAuditRepository executions,
      ImfSchemaDefinitionRepository imfSchemas,
      ImfSchemaRevisionRepository imfSchemaRevisions,
      ImfSchemaRegistry imfSchemaRegistry,
      SecretProvider secretProvider,
      DbCamelRouteLoader routeLoader,
      MappingService mappingService,
      JsonSchemaValidationService schemaValidationService,
      HotReloadService hotReload,
      ConfigReloadNotifier reloadNotifier,
      WorkflowElCompiler elCompiler,
      WorkflowUiValidator uiValidator,
      ObjectMapper objectMapper,
      Map<String, ImfTransformer> javaTransformers,
      Map<String, ImfPredicate> javaPredicates,
      OutboundTokenStore outboundTokenStore) {
    this.workflows = workflows;
    this.revisions = revisions;
    this.routes = routes;
    this.mappings = mappings;
    this.credentials = credentials;
    this.executions = executions;
    this.imfSchemas = imfSchemas;
    this.imfSchemaRevisions = imfSchemaRevisions;
    this.imfSchemaRegistry = imfSchemaRegistry;
    this.secretProvider = secretProvider;
    this.routeLoader = routeLoader;
    this.mappingService = mappingService;
    this.schemaValidationService = schemaValidationService;
    this.hotReload = hotReload;
    this.reloadNotifier = reloadNotifier;
    this.elCompiler = elCompiler;
    this.uiValidator = uiValidator;
    this.objectMapper = objectMapper;
    this.javaTransformers = javaTransformers == null ? Map.of() : Map.copyOf(javaTransformers);
    this.javaPredicates = javaPredicates == null ? Map.of() : Map.copyOf(javaPredicates);
    this.outboundTokenStore = outboundTokenStore;
  }

  @Transactional(readOnly = true)
  public List<WorkflowSummary> listWorkflows() {
    return workflows.findAll().stream()
        .map(
            w ->
                new WorkflowSummary(
                    w.getWorkflowId(),
                    w.getVersion(),
                    w.isEnabled(),
                    w.getStatus(),
                    w.getUpdatedBy(),
                    w.getUpdatedAt()))
        .toList();
  }

  @Transactional(readOnly = true)
  public WorkflowDetail getWorkflow(String workflowId, String version) {
    WorkflowDefinition row =
        workflows
            .findByWorkflowIdAndVersion(workflowId, version)
            .orElseThrow(() -> notFound("Workflow not found: " + workflowId + "@" + version));
    return new WorkflowDetail(
        row.getWorkflowId(),
        row.getVersion(),
        row.getElChain(),
        row.getJsonSchema(),
        row.getUiModel(),
        row.isEnabled(),
        row.getStatus(),
        row.getUpdatedBy(),
        row.getUpdatedAt());
  }

  public void upsertWorkflow(String workflowId, String version, WorkflowUpsertRequest body) {
    if (body == null) {
      throw new PayloadValidationException("request body is required");
    }
    String elChain = body.elChain();
    String uiModelJson = null;
    if (body.uiModel() != null) {
      List<String> errors = uiValidator.validate(body.uiModel(), imfSchemaRegistry.catalog());
      if (!errors.isEmpty()) {
        throw new PayloadValidationException(String.join("; ", errors));
      }
      elChain = elCompiler.compile(body.uiModel());
      uiModelJson = writeJson(body.uiModel());
    }
    requireText(elChain, "elChain");

    ValidationResp elValidation = LiteFlowChainELBuilder.validateWithEx(elChain);
    if (!elValidation.isSuccess()) {
      String msg =
          elValidation.getCause() != null ? elValidation.getCause().getMessage() : "invalid EL";
      throw new PayloadValidationException("Invalid elChain: " + msg);
    }

    if (StringUtils.hasText(body.jsonSchema())) {
      try {
        schemaValidationService.compile(body.jsonSchema());
      } catch (SchemaConfigurationException e) {
        throw new PayloadValidationException("Invalid jsonSchema: " + e.getMessage());
      }
    }

    WorkflowStatus targetStatus =
        body.status() != null ? body.status() : WorkflowStatus.PUBLISHED;
    String actor = currentActor();
    saveWorkflowRow(
        workflowId, version, elChain, uiModelJson, body.jsonSchema(), body.enabled(), targetStatus, actor);
    hotReload.refresh();
    reloadNotifier.notifyReload("workflow:" + workflowId);
  }

  public void publishWorkflow(String workflowId, String version) {
    String actor = currentActor();
    promoteWorkflowToPublished(workflowId, version, actor);
    hotReload.refresh();
    reloadNotifier.notifyReload("workflow:" + workflowId);
  }

  @Transactional(readOnly = true)
  public List<WorkflowRevisionSummary> listRevisions(String workflowId, String version) {
    return revisions.findByWorkflowIdAndVersionOrderByRevisionNoDesc(workflowId, version).stream()
        .map(
            r ->
                new WorkflowRevisionSummary(
                    r.getRevisionNo(),
                    r.getStatus(),
                    r.getElChain(),
                    r.getUpdatedBy(),
                    r.getCreatedAt()))
        .toList();
  }

  public void rollbackWorkflow(String workflowId, String version, int revisionNo) {
    String actor = currentActor();
    applyWorkflowRollback(workflowId, version, revisionNo, actor);
    hotReload.refresh();
    reloadNotifier.notifyReload("workflow:" + workflowId);
  }

  @Transactional
  protected void saveWorkflowRow(
      String workflowId,
      String version,
      String resolvedEl,
      String uiModelJson,
      String jsonSchema,
      Boolean enabled,
      WorkflowStatus status,
      String actor) {
    WorkflowDefinition row =
        workflows
            .findByWorkflowIdAndVersion(workflowId, version)
            .orElseGet(() -> new WorkflowDefinition(workflowId, version, resolvedEl));
    row.setElChain(resolvedEl);
    if (uiModelJson != null) {
      row.setUiModel(uiModelJson);
    }
    if (jsonSchema != null) {
      row.setJsonSchema(jsonSchema);
    }
    if (enabled != null) {
      row.setEnabled(enabled);
    }
    row.setStatus(status);
    row.setUpdatedBy(actor);
    workflows.saveAndFlush(row);
    recordRevision(row, actor);
  }

  @Transactional
  protected void promoteWorkflowToPublished(String workflowId, String version, String actor) {
    WorkflowDefinition row =
        workflows
            .findByWorkflowIdAndVersion(workflowId, version)
            .orElseThrow(() -> notFound("Workflow not found: " + workflowId + "@" + version));
    row.setStatus(WorkflowStatus.PUBLISHED);
    row.setUpdatedBy(actor);
    workflows.saveAndFlush(row);
    recordRevision(row, actor);
  }

  @Transactional
  protected void applyWorkflowRollback(
      String workflowId, String version, int revisionNo, String actor) {
    WorkflowRevision target =
        revisions
            .findByWorkflowIdAndVersionAndRevisionNo(workflowId, version, revisionNo)
            .orElseThrow(
                () ->
                    notFound(
                        "Revision "
                            + revisionNo
                            + " not found for "
                            + workflowId
                            + "@"
                            + version));
    WorkflowDefinition row =
        workflows
            .findByWorkflowIdAndVersion(workflowId, version)
            .orElseThrow(() -> notFound("Workflow not found: " + workflowId + "@" + version));
    row.setElChain(target.getElChain());
    row.setJsonSchema(target.getJsonSchema());
    row.setUiModel(target.getUiModel());
    row.setStatus(WorkflowStatus.PUBLISHED);
    row.setUpdatedBy(actor);
    workflows.saveAndFlush(row);
    recordRevision(row, actor);
  }

  private void recordRevision(WorkflowDefinition row, String actor) {
    int nextRev =
        revisions
            .findTopByWorkflowIdAndVersionOrderByRevisionNoDesc(
                row.getWorkflowId(), row.getVersion())
            .map(r -> r.getRevisionNo() + 1)
            .orElse(1);
    revisions.save(
        new WorkflowRevision(
            row.getWorkflowId(),
            row.getVersion(),
            nextRev,
            row.getStatus(),
            row.getElChain(),
            row.getJsonSchema(),
            row.getUiModel(),
            actor));
  }

  public CompileResponse compile(WorkflowUiModel model) {
    List<String> errors = uiValidator.validate(model, imfSchemaRegistry.catalog());
    if (!errors.isEmpty()) {
      return new CompileResponse(null, errors);
    }
    try {
      return new CompileResponse(elCompiler.compile(model), List.of());
    } catch (RuntimeException ex) {
      return new CompileResponse(null, List.of(ex.getMessage()));
    }
  }

  @Transactional(readOnly = true)
  public List<RouteSummary> listRoutes() {
    return routes.findAll().stream()
        .map(
            r ->
                new RouteSummary(
                    r.getNodeId(),
                    r.isEnabled(),
                    r.getUpdatedAt(),
                    authTypeOf(r.getAuthConfig())))
        .toList();
  }

  @Transactional(readOnly = true)
  public RouteDetail getRoute(String nodeId) {
    CamelRouteDefinition row =
        routes.findByNodeId(nodeId).orElseThrow(() -> notFound("Route not found: " + nodeId));
    return new RouteDetail(
        row.getNodeId(),
        row.getRouteYaml(),
        row.isEnabled(),
        row.getUpdatedAt(),
        AuthConfigJson.parse(row.getAuthConfig(), objectMapper));
  }

  @Transactional(readOnly = true)
  public List<AuthOperationSummary> listAuthOperations() {
    return routes.findAll().stream()
        .map(
            r -> {
              OutboundAuthConfig cfg = AuthConfigJson.parse(r.getAuthConfig(), objectMapper);
              if (cfg == null) {
                return null;
              }
              return new AuthOperationSummary(
                  r.getNodeId(), cfg.authType(), cfg.credentialAlias());
            })
        .filter(s -> s != null)
        .toList();
  }

  public void upsertRoute(String nodeId, RouteUpsertRequest body) {
    if (body == null) {
      throw new PayloadValidationException("request body is required");
    }
    requireText(body.routeYaml(), "routeYaml");
    validateAuthConfig(body.authConfig());
    try {
      routeLoader.validate(nodeId, body.routeYaml());
    } catch (IllegalArgumentException e) {
      throw new PayloadValidationException(e.getMessage());
    }
    saveRouteRow(nodeId, body.routeYaml(), body.enabled(), body.authConfig(), currentActor());
    outboundTokenStore.evict(nodeId);
    hotReload.refresh();
    reloadNotifier.notifyReload("route:" + nodeId);
  }

  @Transactional
  protected void saveRouteRow(
      String nodeId,
      String routeYaml,
      Boolean enabled,
      OutboundAuthConfig authConfig,
      String actor) {
    CamelRouteDefinition row =
        routes
            .findByNodeId(nodeId)
            .orElseGet(() -> new CamelRouteDefinition(nodeId, routeYaml));
    row.setRouteYaml(routeYaml);
    row.setAuthConfig(AuthConfigJson.write(authConfig, objectMapper));
    if (enabled != null) {
      row.setEnabled(enabled);
    }
    row.setUpdatedBy(actor);
    routes.saveAndFlush(row);
  }

  private AuthType authTypeOf(String authConfigJson) {
    OutboundAuthConfig cfg = AuthConfigJson.parse(authConfigJson, objectMapper);
    return cfg == null ? null : cfg.authType();
  }

  private void validateAuthConfig(OutboundAuthConfig config) {
    if (config == null) {
      return;
    }
    requireText(config.credentialAlias(), "authConfig.credentialAlias");
    switch (config.authType()) {
      case STATIC -> {}
      case OAUTH2 -> {
        if (config.tokenUri() == null || config.tokenUri().isBlank()) {
          throw new PayloadValidationException("authConfig.tokenUri is required for OAUTH2");
        }
      }
      case CUSTOM_LOGIN -> {
        if (config.loginUrl() == null || config.loginUrl().isBlank()) {
          throw new PayloadValidationException(
              "authConfig.loginUrl is required for CUSTOM_LOGIN");
        }
      }
    }
  }

  @Transactional(readOnly = true)
  public List<MappingSummary> listMappings() {
    return mappings.findAll().stream()
        .map(
            m ->
                new MappingSummary(
                    m.getMappingId(), m.getDirection(), m.getEngine(), m.getUpdatedAt()))
        .toList();
  }

  @Transactional(readOnly = true)
  public MappingDetail getMapping(String mappingId) {
    MappingDefinition row =
        mappings
            .findByMappingId(mappingId)
            .orElseThrow(() -> notFound("Mapping not found: " + mappingId));
    return new MappingDetail(
        row.getMappingId(),
        row.getDirection(),
        row.getEngine(),
        row.getSpec(),
        row.getUpdatedAt());
  }

  @Transactional
  public void upsertMapping(String mappingId, MappingUpsertRequest body) {
    if (body == null) {
      throw new PayloadValidationException("request body is required");
    }
    if (body.direction() == null) {
      throw new PayloadValidationException("direction must not be null");
    }
    requireText(body.engine(), "engine");
    requireText(body.spec(), "spec");
    try {
      mappingService.validate(body.engine(), body.spec());
    } catch (IllegalArgumentException e) {
      throw new PayloadValidationException(e.getMessage());
    }
    MappingDefinition row =
        mappings
            .findByMappingId(mappingId)
            .orElseGet(
                () ->
                    new MappingDefinition(
                        mappingId, body.direction(), body.engine(), body.spec()));
    row.setDirection(body.direction());
    row.setEngine(body.engine());
    row.setSpec(body.spec());
    row.setUpdatedBy(currentActor());
    mappings.saveAndFlush(row);
    mappingService.evict(mappingId);
  }

  @Transactional(readOnly = true)
  public List<CredentialSummary> listCredentials() {
    Map<String, List<String>> usedByMap = indexCredentialUsages();
    return credentials.findAll().stream()
        .map(
            c ->
                new CredentialSummary(
                    c.getAlias(),
                    c.getMetadata(),
                    c.getUpdatedAt(),
                    List.copyOf(usedByMap.getOrDefault(c.getAlias(), List.of()))))
        .toList();
  }

  @Transactional(readOnly = true)
  public UsedByResponse credentialUsedBy(String alias) {
    if (credentials.findByAlias(alias).isEmpty()) {
      throw notFound("Credential not found: " + alias);
    }
    Map<String, List<String>> usedByMap = indexCredentialUsages();
    return new UsedByResponse(alias, List.copyOf(usedByMap.getOrDefault(alias, List.of())));
  }

  public void upsertCredential(String alias, CredentialUpsertRequest body) {
    if (body == null) {
      throw new PayloadValidationException("request body is required");
    }
    requireText(body.plaintext(), "plaintext");
    String ciphertext = secretProvider.encrypt(body.plaintext());
    saveCredentialRow(alias, ciphertext, body.metadata(), currentActor());
    hotReload.refresh();
    reloadNotifier.notifyReload("credential:" + alias);
  }

  @Transactional
  protected void saveCredentialRow(
      String alias, String ciphertext, String metadata, String actor) {
    ExternalCredential row =
        credentials
            .findByAlias(alias)
            .orElseGet(() -> new ExternalCredential(alias, ciphertext));
    row.setCiphertext(ciphertext);
    if (metadata != null) {
      row.setMetadata(metadata);
    }
    row.setUpdatedBy(actor);
    credentials.saveAndFlush(row);
  }

  @Transactional(readOnly = true)
  public ExecutionAuditPage listExecutions(
      String workflowId, String status, int page, int size) {
    int safePage = Math.max(0, page);
    int safeSize = Math.max(1, Math.min(size, 100));
    Pageable pageable = PageRequest.of(safePage, safeSize);
    boolean hasWorkflow = StringUtils.hasText(workflowId);
    boolean hasStatus = StringUtils.hasText(status);
    String normalizedStatus = hasStatus ? status.trim().toUpperCase(Locale.ROOT) : null;

    Page<WorkflowExecutionAudit> result;
    if (hasWorkflow && hasStatus) {
      result =
          executions.findByWorkflowIdAndStatusOrderByStartedAtDesc(
              workflowId.trim(), normalizedStatus, pageable);
    } else if (hasWorkflow) {
      result = executions.findByWorkflowIdOrderByStartedAtDesc(workflowId.trim(), pageable);
    } else if (hasStatus) {
      result = executions.findByStatusOrderByStartedAtDesc(normalizedStatus, pageable);
    } else {
      result = executions.findAllByOrderByStartedAtDesc(pageable);
    }

    List<ExecutionAuditSummary> items =
        result.getContent().stream()
            .map(
                e ->
                    new ExecutionAuditSummary(
                        e.getId(),
                        e.getTransactionId(),
                        e.getWorkflowId(),
                        e.getWorkflowVersion(),
                        e.getCallerId(),
                        e.getStatus(),
                        e.getDurationMs(),
                        e.getStartedAt(),
                        e.getFinishedAt(),
                        e.getErrorMessage()))
            .toList();
    return new ExecutionAuditPage(
        items,
        result.getNumber(),
        result.getSize(),
        result.getTotalElements(),
        result.getTotalPages());
  }

  @Transactional(readOnly = true)
  public ExecutionAuditDetail getExecution(Long id) {
    WorkflowExecutionAudit row =
        executions
            .findById(id)
            .orElseThrow(() -> notFound("Execution audit not found: " + id));
    List<AuditEntry> trail = parseAuditTrail(row.getAuditTrail());
    return new ExecutionAuditDetail(
        row.getId(),
        row.getTransactionId(),
        row.getWorkflowId(),
        row.getWorkflowVersion(),
        row.getCallerId(),
        row.getStatus(),
        row.getDurationMs(),
        row.getStartedAt(),
        row.getFinishedAt(),
        row.getErrorMessage(),
        trail);
  }

  @Transactional(readOnly = true)
  public ImfSchemaDetail getImfSchema() {
    return imfSchemas
        .findById(ImfSchemaDefinition.GLOBAL_KEY)
        .map(
            row ->
                new ImfSchemaDetail(
                    true,
                    row.getSchemaJson(),
                    row.getDescription(),
                    row.getRevisionNo(),
                    row.getUpdatedBy(),
                    row.getUpdatedAt()))
        .orElseGet(() -> new ImfSchemaDetail(false, null, null, 0, null, null));
  }

  public void upsertImfSchema(ImfSchemaUpsertRequest body) {
    if (body == null) {
      throw new PayloadValidationException("request body is required");
    }
    requireText(body.schemaJson(), "schemaJson");
    validateImfSchema(body.schemaJson());
    saveImfSchemaRow(body.schemaJson(), body.description(), currentActor());
    hotReload.refresh();
    reloadNotifier.notifyReload("imf-schema:" + ImfSchemaDefinition.GLOBAL_KEY);
  }

  @Transactional(readOnly = true)
  public List<ImfFieldDto> listImfSchemaPaths() {
    ImfSchemaCatalog catalog = imfSchemaRegistry.catalog();
    if (catalog.isEmpty()) {
      var rowOpt = imfSchemas.findById(ImfSchemaDefinition.GLOBAL_KEY);
      if (rowOpt.isPresent()) {
        catalog = ImfSchemaCatalog.fromSchemaJson(rowOpt.get().getSchemaJson(), objectMapper);
      }
    }
    return catalog.fields().stream()
        .map(
            f ->
                new ImfFieldDto(
                    f.path(), f.root().name(), f.type(), f.description(), f.enumValues()))
        .toList();
  }

  @Transactional(readOnly = true)
  public List<ImfSchemaRevisionSummary> listImfSchemaRevisions() {
    return imfSchemaRevisions
        .findBySchemaKeyOrderByRevisionNoDesc(ImfSchemaDefinition.GLOBAL_KEY)
        .stream()
        .map(
            r ->
                new ImfSchemaRevisionSummary(
                    r.getRevisionNo(), r.getDescription(), r.getUpdatedBy(), r.getCreatedAt()))
        .toList();
  }

  public void rollbackImfSchema(int revisionNo) {
    applyImfSchemaRollback(revisionNo, currentActor());
    hotReload.refresh();
    reloadNotifier.notifyReload("imf-schema:" + ImfSchemaDefinition.GLOBAL_KEY);
  }

  public ExtensionsSummary listExtensions() {
    return new ExtensionsSummary(
        mappingService.registeredEngines(),
        javaTransformers.keySet().stream().sorted().toList(),
        javaPredicates.keySet().stream().sorted().toList());
  }

  @Transactional
  protected void saveImfSchemaRow(String schemaJson, String description, String actor) {
    ImfSchemaDefinition row = imfSchemas.findById(ImfSchemaDefinition.GLOBAL_KEY).orElse(null);
    int nextRev;
    if (row == null) {
      row = new ImfSchemaDefinition(ImfSchemaDefinition.GLOBAL_KEY, schemaJson, description);
      nextRev = 1;
    } else {
      row.setSchemaJson(schemaJson);
      row.setDescription(description);
      nextRev = row.getRevisionNo() + 1;
    }
    row.setRevisionNo(nextRev);
    row.setUpdatedBy(actor);
    imfSchemas.saveAndFlush(row);
    imfSchemaRevisions.save(
        new ImfSchemaRevision(
            ImfSchemaDefinition.GLOBAL_KEY, nextRev, schemaJson, description, actor));
  }

  @Transactional
  protected void applyImfSchemaRollback(int revisionNo, String actor) {
    ImfSchemaRevision target =
        imfSchemaRevisions
            .findBySchemaKeyAndRevisionNo(ImfSchemaDefinition.GLOBAL_KEY, revisionNo)
            .orElseThrow(() -> notFound("IMF schema revision not found: " + revisionNo));
    validateImfSchema(target.getSchemaJson());
    saveImfSchemaRow(target.getSchemaJson(), target.getDescription(), actor);
  }

  private void validateImfSchema(String schemaJson) {
    try {
      schemaValidationService.compile(schemaJson);
      ImfSchemaCatalog catalog = ImfSchemaCatalog.fromSchemaJson(schemaJson, objectMapper);
      catalog.requestSubSchemaJson().ifPresent(schemaValidationService::compile);
      catalog.enrichedPatchSubSchemaJson().ifPresent(schemaValidationService::compile);
    } catch (SchemaConfigurationException | IllegalArgumentException e) {
      throw new PayloadValidationException("Invalid IMF schema: " + e.getMessage());
    }
  }

  private List<AuditEntry> parseAuditTrail(String json) {
    if (!StringUtils.hasText(json)) {
      return List.of();
    }
    try {
      return objectMapper.readValue(json, AUDIT_TRAIL_TYPE);
    } catch (JsonProcessingException e) {
      return List.of();
    }
  }

  private Map<String, List<String>> indexCredentialUsages() {
    Map<String, List<String>> map = new HashMap<>();
    for (CamelRouteDefinition route : routes.findAll()) {
      String yaml = route.getRouteYaml();
      if (yaml == null) {
        continue;
      }
      Matcher m = CRED_REF_PATTERN.matcher(yaml);
      while (m.find()) {
        String alias = m.group(1);
        List<String> nodes = map.computeIfAbsent(alias, k -> new ArrayList<>());
        if (!nodes.contains(route.getNodeId())) {
          nodes.add(route.getNodeId());
        }
      }
    }
    return map;
  }

  private String writeJson(WorkflowUiModel model) {
    try {
      return objectMapper.writeValueAsString(model);
    } catch (JsonProcessingException e) {
      throw new PayloadValidationException(
          "uiModel is not valid JSON: " + e.getOriginalMessage());
    }
  }

  private static String currentActor() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !StringUtils.hasText(auth.getName())) {
      return "system";
    }
    return auth.getName();
  }

  private static ResponseStatusException notFound(String message) {
    return new ResponseStatusException(HttpStatus.NOT_FOUND, message);
  }

  private static void requireText(String value, String field) {
    if (!StringUtils.hasText(value)) {
      throw new PayloadValidationException(field + " must not be blank");
    }
  }
}
