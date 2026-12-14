package org.ubee.beeflow.engine.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import(BeeFlowTestcontainers.class)
class WorkflowRbacIT {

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

  private void seedHelloWorkflow() {
    routes.save(
        new CamelRouteDefinition(
            "task_hello",
            """
            - route:
                from:
                  uri: direct:task_hello
                  steps:
                    - setBody:
                        constant: '{"hello":"world"}'
                    - unmarshal:
                        json: {}
            """));
    WorkflowDefinition wf = new WorkflowDefinition("hello", "1", "THEN(task_hello);");
    wf.setJsonSchema(SCHEMA);
    workflows.save(wf);
    hotReload.refresh();
  }

  @Test
  void noTokenReturns401() throws Exception {
    seedHelloWorkflow();

    mockMvc
        .perform(
            post("/api/v1/workflows/hello/execute")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": 100}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void tokenWithoutRequiredScopeReturns403() throws Exception {
    seedHelloWorkflow();

    mockMvc
        .perform(
            post("/api/v1/workflows/hello/execute")
                .with(jwt().jwt(builder -> builder.claim("scope", "workflow:other:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": 100}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void tokenWithExecuteScopeReturns200() throws Exception {
    seedHelloWorkflow();

    mockMvc
        .perform(
            post("/api/v1/workflows/hello/execute")
                .with(jwt().jwt(builder -> builder.claim("scope", "workflow:hello:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Caller-Id", "rbac-caller")
                .header("X-Transaction-Id", "tx-rbac-1")
                .content("{\"amount\": 100}"))
        .andExpect(status().isOk());
  }

  @Test
  void unknownEndpointIsDeniedByDefault() throws Exception {
    mockMvc
        .perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/internal/unmapped"))
        .andExpect(status().isUnauthorized());
  }
}
