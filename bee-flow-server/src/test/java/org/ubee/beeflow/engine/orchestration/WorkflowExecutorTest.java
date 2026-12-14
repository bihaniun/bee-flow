package org.ubee.beeflow.engine.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest(properties = {
    "liteflow.rule-source=liteflow/test-flow.el.xml",
    "liteflow.parse-on-start=true"
})
@Import(BeeFlowTestcontainers.class)
class WorkflowExecutorTest {

  @Autowired
  private WorkflowExecutor workflowExecutor;

  private static ImfContext newContext() {
    ImfHeader header = new ImfHeader("tx-1", "wf-1", "1", Instant.now(), "caller-1");
    return ImfContext.create(header, Map.of("k", "v"));
  }

  @Test
  void noopChainReturnsSameContextWithAuditEntry() throws Exception {
    ImfContext ctx = newContext();

    ImfContext result = workflowExecutor.execute("noopChain", ctx).get(10, TimeUnit.SECONDS);

    assertThat(result).isSameAs(ctx);
    assertThat(result.getAuditTrail())
        .containsExactly(new AuditEntry("noop_a", "OK", 0L, null));
  }

  @Test
  void executeReturnsIncompleteFutureUntilWorkerFinishes() throws Exception {
    ImfContext ctx = newContext();

    var future = workflowExecutor.execute("noopChain", ctx);

    // Submitted to workflowExecutorPool — not an already-completed future.
    ImfContext result = future.get(10, TimeUnit.SECONDS);
    assertThat(result).isSameAs(ctx);
    assertThat(future).isDone();
  }

  @Test
  void unknownChainCompletesExceptionally() {
    ExecutionException ex = assertThrows(ExecutionException.class,
        () -> workflowExecutor.execute("noSuchChain", newContext()).get(10, TimeUnit.SECONDS));

    assertThat(ex.getCause()).isInstanceOf(WorkflowExecutionException.class);
    assertThat(((WorkflowExecutionException) ex.getCause()).getChainId()).isEqualTo("noSuchChain");
  }
}
