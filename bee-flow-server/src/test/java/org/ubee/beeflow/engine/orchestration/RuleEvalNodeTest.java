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
class RuleEvalNodeTest {

  private static final String ELIGIBLE_EXPR = "enrichedData.customer.score >= 700";

  @TestConfiguration
  static class TestRoutes {
    @Bean
    RouteBuilder ruleTestRoutes() {
      return new RouteBuilder() {
        @Override
        public void configure() {
          from("direct:task_approve").setBody(exchange -> Map.of("decision", "APPROVE"));
          from("direct:task_reject").setBody(exchange -> Map.of("decision", "REJECT"));
          from("direct:task_review").setBody(exchange -> Map.of("decision", "REVIEW"));
        }
      };
    }
  }

  @Autowired
  private WorkflowExecutor workflowExecutor;

  @Autowired
  private CamelNodeRegistrar registrar;

  @BeforeEach
  void registerNodes() {
    for (String nodeId : new String[] {"task_approve", "task_reject", "task_review"}) {
      registrar.register(nodeId);
    }
  }

  private static void buildChain(String chainId, String el) {
    LiteFlowChainELBuilder.createChain().setChainId(chainId).setEL(el).build();
  }

  private static ImfContext contextWithScore(int score) {
    ImfHeader header = new ImfHeader("tx-1", "wf-1", "1", Instant.now(), "caller-1");
    ImfContext ctx = ImfContext.create(header, Map.of());
    ctx.mergeEnriched(Map.of("customer", Map.of("score", score)));
    return ctx;
  }

  private static void buildEligibilityChain(String chainId) {
    buildChain(chainId,
        "eligible = '{\"expr\":\"" + ELIGIBLE_EXPR + "\"}';"
            + "THEN(IF(rule.data(eligible), task_approve, task_reject));");
  }

  @Test
  void highScoreTakesTrueBranchAndAuditsRule() throws Exception {
    buildEligibilityChain("ruleHighScoreChain");

    ImfContext result = workflowExecutor.execute("ruleHighScoreChain", contextWithScore(720))
        .get(10, TimeUnit.SECONDS);

    assertThat(result.getEnrichedData()).containsEntry("decision", "APPROVE");
    assertThat(result.getAuditTrail()).anySatisfy(e -> {
      assertThat(e.nodeId()).isEqualTo("rule");
      assertThat(e.status()).isEqualTo("TRUE");
      assertThat(e.detail()).isEqualTo(ELIGIBLE_EXPR);
    });
  }

  @Test
  void lowScoreTakesFalseBranchAndAuditsRule() throws Exception {
    buildEligibilityChain("ruleLowScoreChain");

    ImfContext result = workflowExecutor.execute("ruleLowScoreChain", contextWithScore(650))
        .get(10, TimeUnit.SECONDS);

    assertThat(result.getEnrichedData()).containsEntry("decision", "REJECT");
    assertThat(result.getAuditTrail()).anySatisfy(e -> {
      assertThat(e.nodeId()).isEqualTo("rule");
      assertThat(e.status()).isEqualTo("FALSE");
      assertThat(e.detail()).isEqualTo(ELIGIBLE_EXPR);
    });
  }

  @Test
  void sameRuleNodeUsedTwiceWithDifferentDataInOneChain() throws Exception {
    String el = "high = '{\"expr\":\"enrichedData.customer.score >= 700\"}';"
        + "mid = '{\"expr\":\"enrichedData.customer.score >= 600\"}';"
        + "THEN(IF(rule.data(high), task_approve,"
        + " IF(rule.data(mid), task_review, task_reject)));";
    buildChain("ruleNestedChain", el);

    ImfContext mid = workflowExecutor.execute("ruleNestedChain", contextWithScore(650))
        .get(10, TimeUnit.SECONDS);
    ImfContext high = workflowExecutor.execute("ruleNestedChain", contextWithScore(720))
        .get(10, TimeUnit.SECONDS);
    ImfContext low = workflowExecutor.execute("ruleNestedChain", contextWithScore(500))
        .get(10, TimeUnit.SECONDS);

    assertThat(mid.getEnrichedData()).containsEntry("decision", "REVIEW");
    assertThat(mid.getAuditTrail())
        .filteredOn(e -> e.nodeId().equals("rule"))
        .extracting(e -> e.status() + ":" + e.detail())
        .containsExactly(
            "FALSE:enrichedData.customer.score >= 700",
            "TRUE:enrichedData.customer.score >= 600");
    assertThat(high.getEnrichedData()).containsEntry("decision", "APPROVE");
    assertThat(low.getEnrichedData()).containsEntry("decision", "REJECT");
  }

  @Test
  void missingExprFailsChain() {
    buildChain("ruleMissingExprChain",
        "empty = '{\"other\":\"x\"}';"
            + "THEN(IF(rule.data(empty), task_approve, task_reject));");

    ExecutionException ex = assertThrows(ExecutionException.class,
        () -> workflowExecutor.execute("ruleMissingExprChain", contextWithScore(720))
            .get(10, TimeUnit.SECONDS));

    assertThat(ex.getCause()).isInstanceOf(WorkflowExecutionException.class);
    assertThat(ex).hasRootCauseInstanceOf(IllegalArgumentException.class)
        .rootCause().hasMessageContaining("expr");
  }
}
