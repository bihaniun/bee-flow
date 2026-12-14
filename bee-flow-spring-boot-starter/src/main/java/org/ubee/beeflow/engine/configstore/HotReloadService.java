package org.ubee.beeflow.engine.configstore;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.camel.auth.AuthConfigJson;
import org.ubee.beeflow.engine.camel.auth.AuthConfigRegistry;
import org.ubee.beeflow.engine.camel.route.DbCamelRouteLoader;
import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.entities.ImfSchemaDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowStatus;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.configstore.repos.ImfSchemaDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.imf.ImfSchemaCatalog;
import org.ubee.beeflow.engine.orchestration.CamelNodeRegistrar;
import org.ubee.beeflow.engine.orchestration.VersionComparator;
import org.ubee.beeflow.engine.security.JsonSchemaValidationService;
import com.networknt.schema.JsonSchema;
import com.yomahub.liteflow.builder.el.LiteFlowChainELBuilder;
import com.yomahub.liteflow.common.entity.ValidationResp;
import com.yomahub.liteflow.flow.FlowBus;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BinaryOperator;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * Polls the config store and applies enabled Camel routes (as LiteFlow nodes) and workflow EL
 * chains in memory. Routes load before chains because EL parsing needs the nodes.
 *
 * <p>Also watches {@code external_credential.updated_at} so rotating a secret automatically reloads
 * any enabled Camel routes referencing {@code {{cred:<alias>}}}.
 *
 * <p>Only routes and chains loaded by this service are ever replaced or removed. A row that fails
 * to load is logged and skipped; any previously loaded version stays active and the row is retried
 * on the next refresh.
 */
@Service
public class HotReloadService {

  private static final Logger log = LoggerFactory.getLogger(HotReloadService.class);

  private static final BinaryOperator<WorkflowDefinition> LATEST =
      BinaryOperator.maxBy(
          Comparator.comparing(WorkflowDefinition::getUpdatedAt)
              .thenComparing(WorkflowDefinition::getVersion, VersionComparator.INSTANCE));

  private record LoadedWorkflow(Long rowId, Instant updatedAt) {}
  private record LoadedImfSchema(int revisionNo, Instant updatedAt) {}

  private final CamelRouteDefinitionRepository routeRepository;
  private final WorkflowDefinitionRepository workflowRepository;
  private final ExternalCredentialRepository credentialRepository;
  private final ImfSchemaDefinitionRepository imfSchemaRepository;
  private final DbCamelRouteLoader routeLoader;
  private final CamelNodeRegistrar nodeRegistrar;
  private final WorkflowRegistry workflowRegistry;
  private final ImfSchemaRegistry imfSchemaRegistry;
  private final JsonSchemaValidationService schemaValidationService;
  private final ObjectMapper objectMapper;
  private final AuthConfigRegistry authConfigRegistry;
  private final OutboundTokenStore outboundTokenStore;

  private final Map<String, Instant> loadedRoutes = new HashMap<>();
  private final Map<String, LoadedWorkflow> loadedWorkflows = new HashMap<>();
  private final Map<String, Instant> knownCredentials = new HashMap<>();
  private LoadedImfSchema loadedImfSchema;

  public HotReloadService(
      CamelRouteDefinitionRepository routeRepository,
      WorkflowDefinitionRepository workflowRepository,
      ExternalCredentialRepository credentialRepository,
      ImfSchemaDefinitionRepository imfSchemaRepository,
      DbCamelRouteLoader routeLoader,
      CamelNodeRegistrar nodeRegistrar,
      WorkflowRegistry workflowRegistry,
      ImfSchemaRegistry imfSchemaRegistry,
      JsonSchemaValidationService schemaValidationService,
      ObjectMapper objectMapper,
      AuthConfigRegistry authConfigRegistry,
      OutboundTokenStore outboundTokenStore) {
    this.routeRepository = routeRepository;
    this.workflowRepository = workflowRepository;
    this.credentialRepository = credentialRepository;
    this.imfSchemaRepository = imfSchemaRepository;
    this.routeLoader = routeLoader;
    this.nodeRegistrar = nodeRegistrar;
    this.workflowRegistry = workflowRegistry;
    this.imfSchemaRegistry = imfSchemaRegistry;
    this.schemaValidationService = schemaValidationService;
    this.objectMapper = objectMapper;
    this.authConfigRegistry = authConfigRegistry;
    this.outboundTokenStore = outboundTokenStore;
  }

  @Scheduled(
      fixedDelayString = "${beeflow.reload-ms:5000}",
      initialDelayString = "${beeflow.reload-initial-delay-ms:0}")
  public synchronized void refresh() {
    refreshImfSchema();
    Set<String> rotatedAliases = detectRotatedCredentials();
    evictTokensForRotatedCredentials(rotatedAliases);
    refreshRoutes(rotatedAliases);
    refreshAuthConfigRegistry();
    refreshWorkflows();
  }

  private void evictTokensForRotatedCredentials(Set<String> rotatedAliases) {
    if (rotatedAliases.isEmpty()) {
      return;
    }
    for (Map.Entry<String, OutboundAuthConfig> entry : authConfigRegistry.snapshot().entrySet()) {
      if (rotatedAliases.contains(entry.getValue().credentialAlias())) {
        outboundTokenStore.evict(entry.getKey());
        log.info(
            "Evicted outbound token for auth node '{}' after credential rotation",
            entry.getKey());
      }
    }
  }

  private void refreshAuthConfigRegistry() {
    Map<String, OutboundAuthConfig> next = new HashMap<>();
    for (CamelRouteDefinition row : routeRepository.findAllByEnabledTrue()) {
      OutboundAuthConfig config = AuthConfigJson.parse(row.getAuthConfig(), objectMapper);
      if (config != null) {
        next.put(row.getNodeId(), config);
      }
    }
    Map<String, OutboundAuthConfig> previous = authConfigRegistry.snapshot();
    for (Map.Entry<String, OutboundAuthConfig> prev : previous.entrySet()) {
      OutboundAuthConfig updated = next.get(prev.getKey());
      if (updated == null || !Objects.equals(updated, prev.getValue())) {
        outboundTokenStore.evict(prev.getKey());
      }
    }
    for (String nodeId : next.keySet()) {
      if (!previous.containsKey(nodeId)) {
        // new auth op — nothing to evict
      } else if (!Objects.equals(previous.get(nodeId), next.get(nodeId))) {
        outboundTokenStore.evict(nodeId);
      }
    }
    authConfigRegistry.replaceAll(next);
  }

  private void refreshImfSchema() {
    Optional<ImfSchemaDefinition> rowOpt =
        imfSchemaRepository.findById(ImfSchemaDefinition.GLOBAL_KEY);
    if (rowOpt.isEmpty()) {
      if (loadedImfSchema != null) {
        imfSchemaRegistry.clear();
        loadedImfSchema = null;
        log.info("Cleared global IMF schema from registry");
      }
      return;
    }
    ImfSchemaDefinition row = rowOpt.get();
    LoadedImfSchema marker = new LoadedImfSchema(row.getRevisionNo(), row.getUpdatedAt());
    if (Objects.equals(marker, loadedImfSchema)) {
      return;
    }
    try {
      schemaValidationService.compile(row.getSchemaJson());
      ImfSchemaCatalog catalog = ImfSchemaCatalog.fromSchemaJson(row.getSchemaJson(), objectMapper);
      JsonSchema compiledReq =
          catalog.requestSubSchemaJson().map(schemaValidationService::compile).orElse(null);
      JsonSchema compiledEnr =
          catalog.enrichedPatchSubSchemaJson().map(schemaValidationService::compile).orElse(null);
      imfSchemaRegistry.set(
          new ActiveImfSchema(
              row.getSchemaKey(),
              row.getSchemaJson(),
              row.getDescription(),
              row.getRevisionNo(),
              row.getUpdatedBy(),
              row.getUpdatedAt(),
              catalog,
              compiledReq,
              compiledEnr));
      loadedImfSchema = marker;
      log.info("Loaded global IMF schema revision #{}", row.getRevisionNo());
    } catch (RuntimeException e) {
      log.warn("Skipping global IMF schema revision #{}: {}", row.getRevisionNo(), e.getMessage(), e);
    }
  }

  private Set<String> detectRotatedCredentials() {
    Set<String> rotated = new HashSet<>();
    Set<String> currentAliases = new HashSet<>();
    for (ExternalCredential cred : credentialRepository.findAll()) {
      String alias = cred.getAlias();
      currentAliases.add(alias);
      Instant prev = knownCredentials.put(alias, cred.getUpdatedAt());
      if (prev != null && !prev.equals(cred.getUpdatedAt())) {
        rotated.add(alias);
      }
    }
    knownCredentials.keySet().retainAll(currentAliases);
    return rotated;
  }

  private static boolean referencesAnyCredential(String routeYaml, Set<String> aliases) {
    if (routeYaml == null || aliases.isEmpty()) {
      return false;
    }
    for (String alias : aliases) {
      if (routeYaml.contains("{{cred:" + alias + "}}")) {
        return true;
      }
    }
    return false;
  }

  private void refreshRoutes(Set<String> rotatedAliases) {
    Set<String> enabled = new HashSet<>();
    for (CamelRouteDefinition row : routeRepository.findAllByEnabledTrue()) {
      String nodeId = row.getNodeId();
      enabled.add(nodeId);
      boolean credentialRotated = referencesAnyCredential(row.getRouteYaml(), rotatedAliases);
      if (!credentialRotated && row.getUpdatedAt().equals(loadedRoutes.get(nodeId))) {
        continue;
      }
      try {
        routeLoader.load(nodeId, row.getRouteYaml());
        nodeRegistrar.register(nodeId);
        loadedRoutes.put(nodeId, row.getUpdatedAt());
        if (credentialRotated) {
          log.info("Reloaded Camel route for node '{}' due to credential rotation", nodeId);
        } else {
          log.info("Loaded Camel route for node '{}'", nodeId);
        }
      } catch (RuntimeException e) {
        log.warn("Skipping Camel route for node '{}': {}", nodeId, e.getMessage(), e);
      }
    }
    for (String nodeId : Set.copyOf(loadedRoutes.keySet())) {
      if (!enabled.contains(nodeId)) {
        try {
          routeLoader.unload(nodeId);
          FlowBus.getNodeMap().remove(nodeId);
          loadedRoutes.remove(nodeId);
          outboundTokenStore.evict(nodeId);
          log.info("Unloaded Camel route and LiteFlow node '{}'", nodeId);
        } catch (RuntimeException e) {
          log.warn("Failed to unload Camel route for node '{}': {}", nodeId, e.getMessage(), e);
        }
      }
    }
  }

  private void refreshWorkflows() {
    Map<String, WorkflowDefinition> active =
        workflowRepository.findAllByEnabledTrueAndStatus(WorkflowStatus.PUBLISHED).stream()
            .collect(Collectors.toMap(WorkflowDefinition::getWorkflowId, wf -> wf, LATEST));
    for (WorkflowDefinition row : active.values()) {
      String workflowId = row.getWorkflowId();
      LoadedWorkflow current = new LoadedWorkflow(row.getId(), row.getUpdatedAt());
      if (current.equals(loadedWorkflows.get(workflowId))) {
        continue;
      }
      try {
        ValidationResp validation = LiteFlowChainELBuilder.validateWithEx(row.getElChain());
        if (!validation.isSuccess()) {
          throw new IllegalArgumentException(validation.getCause());
        }
        JsonSchema compiledSchema = null;
        if (row.getJsonSchema() != null && !row.getJsonSchema().isBlank()) {
          compiledSchema = schemaValidationService.compile(row.getJsonSchema());
        }
        LiteFlowChainELBuilder.createChain()
            .setChainId(workflowId)
            .setEL(row.getElChain())
            .build();
        workflowRegistry.put(
            new ActiveWorkflow(
                workflowId, row.getVersion(), workflowId, row.getJsonSchema(), compiledSchema));
        loadedWorkflows.put(workflowId, current);
        log.info("Loaded workflow '{}' version '{}'", workflowId, row.getVersion());
      } catch (RuntimeException e) {
        log.warn(
            "Skipping workflow '{}' version '{}': {}",
            workflowId,
            row.getVersion(),
            e.getMessage(),
            e);
      }
    }
    for (String workflowId : Set.copyOf(loadedWorkflows.keySet())) {
      if (!active.containsKey(workflowId)) {
        FlowBus.removeChain(workflowId);
        workflowRegistry.remove(workflowId);
        loadedWorkflows.remove(workflowId);
        log.info("Removed workflow '{}'", workflowId);
      }
    }
  }
}
