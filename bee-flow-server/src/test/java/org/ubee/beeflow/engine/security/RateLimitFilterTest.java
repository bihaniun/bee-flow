package org.ubee.beeflow.engine.security;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(BeeFlowTestcontainers.class)
@TestPropertySource(
    properties = {
      "beeflow.rate-limit.capacity=2",
      "beeflow.rate-limit.window-seconds=60"
    })
class RateLimitFilterTest {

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
  @Autowired private StringRedisTemplate redis;

  @BeforeEach
  @AfterEach
  void clean() {
    workflows.deleteAll();
    routes.deleteAll();
    hotReload.refresh();
    var keys = redis.keys("rate:*");
    if (keys != null && !keys.isEmpty()) {
      redis.delete(keys);
    }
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

  private static RequestPostProcessor rateLimitJwt() {
    return jwt()
        .jwt(
            builder ->
                builder
                    .subject("rate-limit-client")
                    .claim("scope", "workflow:hello:execute"));
  }

  @Test
  void exceedingCapacityReturns429() throws Exception {
    seedHelloWorkflow();

    for (int i = 0; i < 2; i++) {
      mockMvc
          .perform(
              post("/api/v1/workflows/hello/execute")
                  .with(rateLimitJwt())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content("{\"amount\": 100}"))
          .andExpect(status().isOk());
    }

    mockMvc
        .perform(
            post("/api/v1/workflows/hello/execute")
                .with(rateLimitJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": 100}"))
        .andExpect(status().isTooManyRequests())
        .andExpect(jsonPath("$.message").value("Rate limit exceeded"));
  }
}
