package org.ubee.beeflow.engine.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutionException;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutor;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "beeflow.workflow.execute-timeout=200ms")
@AutoConfigureMockMvc
@Import(BeeFlowTestcontainers.class)
class WorkflowControllerHardeningTest {

  private static final String PLANTED = "PLANTED_INTERNAL_SQL_DETAIL";

  @Autowired private MockMvc mockMvc;
  @Autowired private HotReloadService hotReload;
  @Autowired private WorkflowDefinitionRepository workflows;
  @Autowired private CamelRouteDefinitionRepository routes;

  @MockBean private WorkflowExecutor executor;

  @BeforeEach
  void seedWorkflow() {
    workflows.deleteAll();
    routes.deleteAll();
    hotReload.refresh();
    routes.save(new CamelRouteDefinition("task_harden", """
        - route:
            from:
              uri: direct:task_harden
              steps:
                - setBody:
                    constant: '{"ok":true}'
                - unmarshal:
                    json: {}
        """));
    workflows.save(new WorkflowDefinition("harden", "1", "THEN(task_harden);"));
    hotReload.refresh();
  }

  @AfterEach
  void cleanConfigStore() {
    workflows.deleteAll();
    routes.deleteAll();
    hotReload.refresh();
  }

  @Test
  void executionFailure502BodyOmitsInternalCauseDetail() throws Exception {
    when(executor.execute(anyString(), any(ImfContext.class)))
        .thenReturn(
            CompletableFuture.failedFuture(
                new WorkflowExecutionException(
                    "harden", new RuntimeException(PLANTED))));

    mockMvc
        .perform(
            post("/api/v1/workflows/harden/execute")
                .with(jwt().jwt(builder -> builder.claim("scope", "workflow:harden:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.message").exists())
        .andExpect(content().string(not(containsString(PLANTED))));
  }

  @Test
  void timeoutCancelsFutureAndReturns502WithoutInternalDetail() throws Exception {
    CompletableFuture<ImfContext> hanging = spy(new CompletableFuture<>());
    when(executor.execute(anyString(), any(ImfContext.class))).thenReturn(hanging);

    mockMvc
        .perform(
            post("/api/v1/workflows/harden/execute")
                .with(jwt().jwt(builder -> builder.claim("scope", "workflow:harden:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.message").exists())
        .andExpect(content().string(not(containsString("TimeoutException"))));

    verify(hanging).cancel(true);
  }
}
