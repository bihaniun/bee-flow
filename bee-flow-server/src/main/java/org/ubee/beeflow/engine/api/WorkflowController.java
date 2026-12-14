package org.ubee.beeflow.engine.api;

import org.ubee.beeflow.engine.configstore.ActiveImfSchema;
import org.ubee.beeflow.engine.configstore.ActiveWorkflow;
import org.ubee.beeflow.engine.configstore.ImfSchemaRegistry;
import org.ubee.beeflow.engine.configstore.WorkflowRegistry;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutionException;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutor;
import org.ubee.beeflow.engine.security.JsonSchemaValidationService;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Workflow invoke API. {@code beeflow.workflow.execute-timeout} only bounds waiting on the
 * executor future (and best-effort {@code cancel(true)} interrupt of the worker thread). LiteFlow
 * still runs synchronously on that worker; operators must configure Camel route/endpoint timeouts
 * to bound hung downstream I/O in v1.
 */
@RestController
@RequestMapping("/api/v1/workflows")
public class WorkflowController {

  private final WorkflowRegistry registry;
  private final ImfSchemaRegistry imfSchemaRegistry;
  private final JsonSchemaValidationService validationService;
  private final WorkflowExecutor executor;
  private final Duration executeTimeout;

  public WorkflowController(
      WorkflowRegistry registry,
      ImfSchemaRegistry imfSchemaRegistry,
      JsonSchemaValidationService validationService,
      WorkflowExecutor executor,
      @Value("${beeflow.workflow.execute-timeout:30s}") Duration executeTimeout) {
    this.registry = registry;
    this.imfSchemaRegistry = imfSchemaRegistry;
    this.validationService = validationService;
    this.executor = executor;
    this.executeTimeout = executeTimeout;
  }

  @PostMapping(path = "/{workflowId}/execute", consumes = MediaType.APPLICATION_JSON_VALUE)
  public WorkflowInvokeResponse execute(
      @PathVariable String workflowId,
      @RequestBody Map<String, Object> payload,
      @RequestHeader(value = "X-Caller-Id", defaultValue = "anonymous") String callerId,
      @RequestHeader(value = "X-Transaction-Id", required = false) String transactionId) {
    ActiveWorkflow active =
        registry.find(workflowId).orElseThrow(() -> new WorkflowNotFoundException(workflowId));

    if (active.compiledSchema() != null) {
      validationService.validateCompiled(active.compiledSchema(), payload);
    } else if (active.jsonSchema() != null && !active.jsonSchema().isBlank()) {
      validationService.validate(active.jsonSchema(), payload);
    } else {
      imfSchemaRegistry
          .get()
          .map(ActiveImfSchema::compiledRequestSchema)
          .ifPresent(globalReq -> validationService.validateCompiled(globalReq, payload));
    }

    String txId =
        (transactionId == null || transactionId.isBlank())
            ? UUID.randomUUID().toString()
            : transactionId;
    ImfHeader header =
        new ImfHeader(txId, workflowId, active.version(), Instant.now(), callerId);
    ImfContext ctx = ImfContext.create(header, payload);

    CompletableFuture<ImfContext> future = executor.execute(active.chainId(), ctx);
    try {
      ImfContext result = future.get(executeTimeout.toMillis(), TimeUnit.MILLISECONDS);
      return WorkflowInvokeResponse.from(result);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof WorkflowExecutionException wex) {
        throw wex;
      }
      throw new WorkflowExecutionException(active.chainId(), cause);
    } catch (TimeoutException e) {
      future.cancel(true);
      throw new WorkflowExecutionException(active.chainId(), e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      future.cancel(true);
      throw new WorkflowExecutionException(active.chainId(), e);
    }
  }
}
