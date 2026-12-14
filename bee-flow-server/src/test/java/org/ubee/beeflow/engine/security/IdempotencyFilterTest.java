package org.ubee.beeflow.engine.security;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import({BeeFlowTestcontainers.class, IdempotencyFilterTest.SideEffectConfig.class})
class IdempotencyFilterTest {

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
    redis.delete("side:count");
    var keys = redis.keys("idem:*");
    if (keys != null && !keys.isEmpty()) {
      redis.delete(keys);
    }
  }

  private void seedSideEffectWorkflow() {
    routes.save(
        new CamelRouteDefinition(
            "task_side",
            """
            - route:
                from:
                  uri: direct:task_side
                  steps:
                    - to:
                        uri: "bean:sideEffectCounter?method=increment"
                    - setBody:
                        constant: '{"side":"done"}'
                    - unmarshal:
                        json: {}
            """));
    WorkflowDefinition wf = new WorkflowDefinition("sidefx", "1", "THEN(task_side);");
    wf.setJsonSchema(SCHEMA);
    workflows.save(wf);
    hotReload.refresh();
  }

  private static RequestPostProcessor sideJwt() {
    return jwt()
        .jwt(
            builder ->
                builder.subject("idem-client").claim("scope", "workflow:sidefx:execute"));
  }

  @Test
  void duplicateIdempotencyKeyReturnsCachedBodyAndRunsSideEffectOnce() throws Exception {
    seedSideEffectWorkflow();
    redis.opsForValue().set("side:count", "0");

    MvcResult first =
        mockMvc
            .perform(
                post("/api/v1/workflows/sidefx/execute")
                    .with(sideJwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", "key-1")
                    .content("{\"amount\": 1}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enrichedData.side").value("done"))
            .andReturn();

    MvcResult second =
        mockMvc
            .perform(
                post("/api/v1/workflows/sidefx/execute")
                    .with(sideJwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", "key-1")
                    .content("{\"amount\": 1}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enrichedData.side").value("done"))
            .andReturn();

    assertThat(second.getResponse().getContentAsString())
        .isEqualTo(first.getResponse().getContentAsString());
    assertThat(redis.opsForValue().get("side:count")).isEqualTo("1");
  }

  @Test
  void non2xxDoesNotCache_allowsRetryWithSameIdempotencyKey() throws Exception {
    seedSideEffectWorkflow();
    redis.opsForValue().set("side:count", "0");

    mockMvc
        .perform(
            post("/api/v1/workflows/sidefx/execute")
                .with(sideJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "key-retry")
                .content("{}"))
        .andExpect(status().isBadRequest());

    assertThat(redis.opsForValue().get("idem:idem-client:sidefx:key-retry")).isNull();

    mockMvc
        .perform(
            post("/api/v1/workflows/sidefx/execute")
                .with(sideJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "key-retry")
                .content("{\"amount\": 1}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enrichedData.side").value("done"));

    assertThat(redis.opsForValue().get("side:count")).isEqualTo("1");
  }

  @Test
  void sameIdempotencyKeyWithDifferentPayloadReturns422() throws Exception {
    seedSideEffectWorkflow();
    redis.opsForValue().set("side:count", "0");

    mockMvc
        .perform(
            post("/api/v1/workflows/sidefx/execute")
                .with(sideJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "key-mismatch")
                .content("{\"amount\": 1}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/v1/workflows/sidefx/execute")
                .with(sideJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "key-mismatch")
                .content("{\"amount\": 2}"))
        .andExpect(status().isUnprocessableEntity());

    assertThat(redis.opsForValue().get("side:count")).isEqualTo("1");
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class SideEffectConfig {
    @Bean
    SideEffectCounter sideEffectCounter(StringRedisTemplate redis) {
      return new SideEffectCounter(redis);
    }
  }

  static class SideEffectCounter {
    private final StringRedisTemplate redis;

    SideEffectCounter(StringRedisTemplate redis) {
      this.redis = redis;
    }

    public void increment() {
      redis.opsForValue().increment("side:count");
    }
  }
}
