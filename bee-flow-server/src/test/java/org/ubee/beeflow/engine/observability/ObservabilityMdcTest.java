package org.ubee.beeflow.engine.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutor;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Verifies IMF correlation keys land in MDC during execute. Uses the test {@code noop_a} node so
 * the assertion does not depend on Camel {@code direct:} consumers (which can race across cached
 * Spring test contexts sharing Postgres + scheduled hot-reload).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(BeeFlowTestcontainers.class)
class ObservabilityMdcTest {

  private static final String WORKFLOW_ID = "mdc_corr";
  private static final String TX_ID = "tx-mdc-1";

  private static final String SCHEMA =
      """
      {
        "type": "object",
        "properties": {
          "amount": { "type": "number" }
        },
        "required": ["amount"],
        "additionalProperties": true
      }
      """;

  @Autowired private MockMvc mockMvc;
  @Autowired private HotReloadService hotReload;
  @Autowired private WorkflowDefinitionRepository workflows;
  @Autowired private CamelRouteDefinitionRepository routes;

  @BeforeEach
  @AfterEach
  void cleanConfigStore() {
    workflows.deleteAll();
    routes.deleteAll();
    hotReload.refresh();
  }

  private void seedNoopWorkflow() {
    WorkflowDefinition wf = new WorkflowDefinition(WORKFLOW_ID, "1", "THEN(noop_a);");
    wf.setJsonSchema(SCHEMA);
    workflows.save(wf);
    hotReload.refresh();
  }

  private static RequestPostProcessor workflowExecuteJwt(String workflowId) {
    return jwt().jwt(builder -> builder.claim("scope", "workflow:" + workflowId + ":execute"));
  }

  @Test
  void executePutsTransactionAndWorkflowIdInMdc() throws Exception {
    seedNoopWorkflow();

    Logger logger = (Logger) LoggerFactory.getLogger(WorkflowExecutor.class);
    ListAppender<ILoggingEvent> listAppender = new ListAppender<>();
    listAppender.start();
    logger.addAppender(listAppender);
    try {
      mockMvc
          .perform(
              post("/api/v1/workflows/" + WORKFLOW_ID + "/execute")
                  .with(workflowExecuteJwt(WORKFLOW_ID))
                  .contentType(MediaType.APPLICATION_JSON)
                  .header("X-Caller-Id", "mdc-caller")
                  .header("X-Transaction-Id", TX_ID)
                  .content("{\"amount\": 100}"))
          .andExpect(status().isOk());

      assertThat(listAppender.list)
          .anySatisfy(
              event -> {
                assertThat(event.getFormattedMessage()).contains("Executing workflow");
                assertThat(event.getMDCPropertyMap())
                    .containsEntry("transactionId", TX_ID)
                    .containsEntry("workflowId", WORKFLOW_ID);
              });
    } finally {
      logger.detachAppender(listAppender);
    }
  }
}
