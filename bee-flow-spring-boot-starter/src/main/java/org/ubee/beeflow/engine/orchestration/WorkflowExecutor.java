package org.ubee.beeflow.engine.orchestration;

import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.observability.ImfMdc;
import org.ubee.beeflow.engine.spi.AuditSink;
import com.yomahub.liteflow.core.FlowExecutor;
import com.yomahub.liteflow.flow.LiteflowResponse;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Runs a LiteFlow chain with the given {@link ImfContext} as the context bean, so nodes access it
 * via {@code getContextBean(ImfContext.class)}.
 *
 * <p>Execution is submitted to the bounded {@code workflowExecutorPool} so callers can {@code
 * future.get(timeout)} and {@code cancel(true)}. LiteFlow itself still runs synchronously on that
 * worker: interrupt is best-effort and typically will <em>not</em> stop an in-flight Camel
 * exchange. {@code beeflow.workflow.execute-timeout} only bounds waiting on the future — operators
 * must set Camel route / endpoint timeouts as the real I/O bound for v1.
 */
@Service
public class WorkflowExecutor {

  private static final Logger log = LoggerFactory.getLogger(WorkflowExecutor.class);

  private final FlowExecutor flowExecutor;
  private final ExecutorService workflowExecutorPool;
  private final AuditSink auditSink;

  public WorkflowExecutor(
      FlowExecutor flowExecutor,
      @Qualifier("workflowExecutorPool") ExecutorService workflowExecutorPool,
      AuditSink auditSink) {
    this.flowExecutor = flowExecutor;
    this.workflowExecutorPool = workflowExecutorPool;
    this.auditSink = auditSink;
  }

  public CompletableFuture<ImfContext> execute(String chainId, ImfContext ctx) {
    Objects.requireNonNull(chainId, "chainId must not be null");
    Objects.requireNonNull(ctx, "ctx must not be null");
    return CompletableFuture.supplyAsync(() -> runChain(chainId, ctx), workflowExecutorPool);
  }

  private ImfContext runChain(String chainId, ImfContext ctx) {
    ImfMdc.put(ctx.getHeader());
    boolean success = false;
    Throwable error = null;
    try {
      log.info("Executing workflow");
      LiteflowResponse response;
      try {
        response = flowExecutor.execute2Resp(chainId, null, ctx);
      } catch (RuntimeException e) {
        error = e;
        throw new WorkflowExecutionException(chainId, e);
      }
      if (!response.isSuccess()) {
        error = response.getCause();
        throw new WorkflowExecutionException(chainId, response.getCause());
      }
      success = true;
      return ctx;
    } finally {
      try {
        auditSink.record(ctx, success, error);
      } catch (RuntimeException sinkEx) {
        log.warn("AuditSink failed for workflow '{}': {}", chainId, sinkEx.getMessage(), sinkEx);
      }
      ImfMdc.clear();
    }
  }
}
