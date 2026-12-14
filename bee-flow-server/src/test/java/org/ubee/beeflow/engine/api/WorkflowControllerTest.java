package org.ubee.beeflow.engine.api;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.ubee.beeflow.engine.configstore.ActiveWorkflow;
import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.WorkflowRegistry;
import org.ubee.beeflow.engine.configstore.WorkflowRegistryMutator;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(BeeFlowTestcontainers.class)
class WorkflowControllerTest {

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
  @Autowired private WorkflowRegistry registry;
  @Autowired private WorkflowDefinitionRepository workflows;
  @Autowired private CamelRouteDefinitionRepository routes;

  @BeforeEach
  @AfterEach
  void cleanConfigStore() {
    workflows.deleteAll();
    routes.deleteAll();
    hotReload.refresh();
  }

  private static String constantRoute(String nodeId, String json) {
    return """
        - route:
            from:
              uri: direct:%s
              steps:
                - setBody:
                    constant: '%s'
                - unmarshal:
                    json: {}
        """.formatted(nodeId, json);
  }

  private void seedHelloWorkflow() {
    routes.save(new CamelRouteDefinition("task_hello",
        constantRoute("task_hello", "{\"hello\":\"world\"}")));
    WorkflowDefinition wf = new WorkflowDefinition("hello", "1", "THEN(task_hello);");
    wf.setJsonSchema(SCHEMA);
    workflows.save(wf);
    hotReload.refresh();
  }

  private static RequestPostProcessor workflowExecuteJwt(String workflowId) {
    return jwt().jwt(builder -> builder.claim("scope", "workflow:" + workflowId + ":execute"));
  }

  @Test
  void executeReturnsEnrichedData() throws Exception {
    seedHelloWorkflow();

    mockMvc
        .perform(
            post("/api/v1/workflows/hello/execute")
                .with(workflowExecuteJwt("hello"))
                .contentType(MediaType.APPLICATION_JSON)
                .header("X-Caller-Id", "test-caller")
                .header("X-Transaction-Id", "tx-api-1")
                .content("{\"amount\": 100, \"optionalNote\": null}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.header.transactionId").value("tx-api-1"))
        .andExpect(jsonPath("$.header.workflowId").value("hello"))
        .andExpect(jsonPath("$.header.workflowVersion").value("1"))
        .andExpect(jsonPath("$.header.callerId").value("test-caller"))
        .andExpect(jsonPath("$.requestData.amount").value(100))
        .andExpect(jsonPath("$.requestData.optionalNote").value(nullValue()))
        .andExpect(jsonPath("$.enrichedData.hello").value("world"))
        .andExpect(jsonPath("$.auditTrail").isArray());
  }

  @Test
  void invalidPayloadReturns400() throws Exception {
    seedHelloWorkflow();

    mockMvc
        .perform(
            post("/api/v1/workflows/hello/execute")
                .with(workflowExecuteJwt("hello"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": \"not-a-number\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").exists());
  }

  @Test
  void unknownWorkflowReturns404() throws Exception {
    mockMvc
        .perform(
            post("/api/v1/workflows/missing/execute")
                .with(workflowExecuteJwt("missing"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": 1}"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.message").exists());
  }

  @Test
  void missingRequiredFieldReturns400() throws Exception {
    seedHelloWorkflow();

    mockMvc
        .perform(
            post("/api/v1/workflows/hello/execute")
                .with(workflowExecuteJwt("hello"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void malformedStoredSchemaReturns500() throws Exception {
    // jsonb rejects invalid JSON; inject ActiveWorkflow with unparseable schema text.
    WorkflowRegistryMutator.put(
        registry, new ActiveWorkflow("badschema", "1", "badschema", "{ not valid json"));

    mockMvc
        .perform(
            post("/api/v1/workflows/badschema/execute")
                .with(workflowExecuteJwt("badschema"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": 1}"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.message").exists());
  }
}
