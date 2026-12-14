package org.ubee.beeflow.engine.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import com.yomahub.liteflow.builder.el.LiteFlowChainELBuilder;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class CamelGenericNodeTest {

  @TestConfiguration
  static class TestRoutes {
    @Bean
    RouteBuilder bridgeTestRoutes() {
      return new RouteBuilder() {
        @Override
        public void configure() {
          from("direct:task_echo").setBody(exchange -> Map.of("echo", true));
          from("direct:task_readReq").setBody(exchange -> Map.of(
              "seenAmount",
              exchange.getIn().getBody(ImfContext.class).getRequestData().get("amount")));
          from("direct:task_boom").process(exchange -> {
            throw new IllegalStateException("boom from route");
          });
          from("direct:task_string").setBody(exchange -> "not a map");
        }
      };
    }
  }

  @Autowired
  private WorkflowExecutor workflowExecutor;

  @Autowired
  private CamelNodeRegistrar registrar;

  @BeforeEach
  void registerNodesAndChains() {
    for (String nodeId : new String[] {"task_echo", "task_readReq", "task_boom", "task_string"}) {
      registrar.register(nodeId);
      LiteFlowChainELBuilder.createChain()
          .setChainId(nodeId + "Chain")
          .setEL("THEN(" + nodeId + ")")
          .build();
    }
  }

  private static ImfContext newContext() {
    ImfHeader header = new ImfHeader("tx-1", "wf-1", "1", Instant.now(), "caller-1");
    return ImfContext.create(header, Map.of("amount", 42));
  }

  @Test
  void echoRouteResultIsMergedAndAudited() throws Exception {
    ImfContext result =
        workflowExecutor.execute("task_echoChain", newContext()).get(10, TimeUnit.SECONDS);

    assertThat(result.getEnrichedData()).containsEntry("echo", true);
    assertThat(result.getAuditTrail())
        .anySatisfy(e -> {
          assertThat(e.nodeId()).isEqualTo("task_echo");
          assertThat(e.status()).isEqualTo("OK");
        });
  }

  @Test
  void routeReceivesImfContextAsBody() throws Exception {
    ImfContext result =
        workflowExecutor.execute("task_readReqChain", newContext()).get(10, TimeUnit.SECONDS);

    assertThat(result.getEnrichedData()).containsEntry("seenAmount", 42);
  }

  @Test
  void routeExceptionFailsChainAndRecordsFailedAudit() {
    ImfContext ctx = newContext();

    ExecutionException ex = assertThrows(ExecutionException.class,
        () -> workflowExecutor.execute("task_boomChain", ctx).get(10, TimeUnit.SECONDS));

    assertThat(ex.getCause()).isInstanceOf(WorkflowExecutionException.class);
    assertThat(ctx.getAuditTrail())
        .anySatisfy(e -> {
          assertThat(e.nodeId()).isEqualTo("task_boom");
          assertThat(e.status()).isEqualTo("FAILED");
          assertThat(e.detail()).contains("boom from route");
        });
  }

  @Test
  void nonMapRouteBodyFailsChainNamingNode() {
    ExecutionException ex = assertThrows(ExecutionException.class,
        () -> workflowExecutor.execute("task_stringChain", newContext()).get(10, TimeUnit.SECONDS));

    assertThat(ex.getCause()).isInstanceOf(WorkflowExecutionException.class);
    assertThat(findInCauseChain(ex, IllegalStateException.class))
        .isNotNull()
        .hasMessageContaining("task_string");
  }

  private static Throwable findInCauseChain(Throwable t, Class<? extends Throwable> type) {
    for (Throwable c = t; c != null; c = c.getCause() == c ? null : c.getCause()) {
      if (type.isInstance(c)) {
        return c;
      }
    }
    return null;
  }
}
