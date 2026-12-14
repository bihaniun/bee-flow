package org.ubee.beeflow.engine.api;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ImfSchemaDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ImfSchemaRevisionRepository;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowRevisionRepository;
import org.ubee.beeflow.engine.imf.ImfSliceReader;
import org.ubee.beeflow.engine.spi.ImfPredicate;
import org.ubee.beeflow.engine.spi.ImfTransformer;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;

@SpringBootTest
@AutoConfigureMockMvc
@Import({BeeFlowTestcontainers.class, ImfSchemaAdminIT.TestJavaExtensions.class})
class ImfSchemaAdminIT {

  @TestConfiguration(proxyBeanMethods = false)
  static class TestJavaExtensions {

    record AmountRequest(int amount) {}

    @Bean("uppercaseName")
    ImfTransformer uppercaseName() {
      return input -> {
        @SuppressWarnings("unchecked")
        Map<String, Object> m = (Map<String, Object>) input;
        String name = String.valueOf(m.getOrDefault("name", "")).toUpperCase();
        return Map.of("customer", Map.of("name", name));
      };
    }

    @Bean("isHighAmount")
    ImfPredicate isHighAmount(ImfSliceReader reader) {
      return ctx -> {
        AmountRequest req = reader.readRequest(ctx, AmountRequest.class);
        return req != null && req.amount() >= 1000;
      };
    }
  }

  private static final String GLOBAL_SCHEMA_V1 =
      """
      {
        "$schema": "http://json-schema.org/draft-07/schema#",
        "type": "object",
        "properties": {
          "requestData": {
            "type": "object",
            "required": ["amount"],
            "properties": {
              "amount": { "type": "integer", "description": "Requested amount" },
              "customerId": { "type": "string" }
            }
          },
          "enrichedData": {
            "type": "object",
            "properties": {
              "customer": {
                "type": "object",
                "properties": {
                  "name": { "type": "string" }
                }
              },
              "scores": {
                "type": "object",
                "properties": {
                  "bureau": { "type": "integer" }
                }
              }
            }
          }
        }
      }
      """;

  private static final String GLOBAL_SCHEMA_V2 =
      """
      {
        "$schema": "http://json-schema.org/draft-07/schema#",
        "type": "object",
        "properties": {
          "requestData": {
            "type": "object",
            "properties": {
              "amount": { "type": "integer" }
            }
          },
          "enrichedData": {
            "type": "object",
            "properties": {
              "decision": { "type": "string" }
            }
          }
        }
      }
      """;

  @Autowired private MockMvc mockMvc;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private HotReloadService hotReload;
  @Autowired private ImfSchemaDefinitionRepository imfSchemas;
  @Autowired private ImfSchemaRevisionRepository imfSchemaRevisions;
  @Autowired private WorkflowDefinitionRepository workflows;
  @Autowired private WorkflowRevisionRepository workflowRevisions;
  @Autowired private CamelRouteDefinitionRepository routes;
  @Autowired private MappingDefinitionRepository mappings;

  @BeforeEach
  @AfterEach
  void clean() {
    workflows.deleteAll();
    workflowRevisions.deleteAll();
    routes.deleteAll();
    mappings.deleteAll();
    imfSchemas.deleteAll();
    imfSchemaRevisions.deleteAll();
    hotReload.refresh();
  }

  private static RequestPostProcessor adminJwt() {
    return jwt()
        .jwt(b -> b.subject("schema-admin"))
        .authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
  }

  @Test
  void globalSchemaCrudRevisionsRollbackAndPathCatalog() throws Exception {
    mockMvc
        .perform(get("/api/v1/admin/imf-schema").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configured").value(false));

    // Invalid schema rejected with 400
    mockMvc
        .perform(
            put("/api/v1/admin/imf-schema")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("schemaJson", "{\"type\":\"object\",\"properties\":{\"x\":{\"type\":\"string\"}}}"))))
        .andExpect(status().isBadRequest());

    // Save rev #1
    mockMvc
        .perform(
            put("/api/v1/admin/imf-schema")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("schemaJson", GLOBAL_SCHEMA_V1, "description", "Initial IMF"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/v1/admin/imf-schema").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configured").value(true))
        .andExpect(jsonPath("$.revisionNo").value(1))
        .andExpect(jsonPath("$.updatedBy").value("schema-admin"));

    mockMvc
        .perform(get("/api/v1/admin/imf-schema/paths").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.path=='requestData.amount')].type", hasItem("integer")))
        .andExpect(jsonPath("$[?(@.path=='enrichedData.scores.bureau')].type", hasItem("integer")));

    // Save rev #2
    mockMvc
        .perform(
            put("/api/v1/admin/imf-schema")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("schemaJson", GLOBAL_SCHEMA_V2, "description", "v2"))))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/v1/admin/imf-schema/revisions").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(2)))
        .andExpect(jsonPath("$[0].revisionNo").value(2));

    // Roll back to rev #1 -> creates rev #3 with rev #1 schema
    mockMvc
        .perform(post("/api/v1/admin/imf-schema/rollback/1").with(adminJwt()))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/v1/admin/imf-schema").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.revisionNo").value(3))
        .andExpect(jsonPath("$.description").value("Initial IMF"));
  }

  @Test
  void extensionsDiscoveryAndSchemaAwareCompileAndJavaExecution() throws Exception {
    mockMvc
        .perform(get("/api/v1/admin/extensions").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.mappingEngines", hasItem("JOLT")))
        .andExpect(jsonPath("$.mappingEngines", hasItem("JAVA")))
        .andExpect(jsonPath("$.javaTransformers", hasItem("uppercaseName")))
        .andExpect(jsonPath("$.javaPredicates", hasItem("isHighAmount")));

    // Upload global IMF schema
    mockMvc
        .perform(
            put("/api/v1/admin/imf-schema")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("schemaJson", GLOBAL_SCHEMA_V1, "description", "Global"))))
        .andExpect(status().isOk());

    // Compile rejects ordering operator 'gte' on string field 'enrichedData.customer.name'
    String badCompile =
        """
        {
          "uiModel": {
            "stages": [
              {
                "type": "matrix",
                "rows": [
                  { "path": "enrichedData.customer.name", "op": "gte", "value": 100, "goto": "task_a" },
                  { "op": "default", "goto": "task_b" }
                ]
              }
            ]
          }
        }
        """;
    mockMvc
        .perform(
            post("/api/v1/admin/workflows/loan/versions/1/compile")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(badCompile))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.errors[0]", containsString("enrichedData.customer.name")));

    // Wire JAVA mapping + route + bean:isHighAmount rule and invoke without workflow-level jsonSchema
    mockMvc
        .perform(
            put("/api/v1/admin/mappings/from-java-upper")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of(
                            "direction",
                            "FROM",
                            "engine",
                            "JAVA",
                            "spec",
                            "{\"bean\":\"uppercaseName\"}"))))
        .andExpect(status().isOk());

    String routeUpper =
        """
        - route:
            from:
              uri: direct:task_upper
              steps:
                - setBody:
                    constant: '{"name":"ada"}'
                - unmarshal:
                    json: {}
                - setHeader:
                    name: beeflowMappingId
                    constant: from-java-upper
                - bean:
                    ref: mappingTransformProcessors
                    method: fromTransform
        """;
    String routeHigh =
        """
        - route:
            from:
              uri: direct:task_high
              steps:
                - setBody:
                    constant: '{"tier":"HIGH"}'
                - unmarshal:
                    json: {}
        """;
    String routeLow =
        """
        - route:
            from:
              uri: direct:task_low
              steps:
                - setBody:
                    constant: '{"tier":"LOW"}'
                - unmarshal:
                    json: {}
        """;
    for (var entry :
        Map.of("task_upper", routeUpper, "task_high", routeHigh, "task_low", routeLow).entrySet()) {
      mockMvc
          .perform(
              put("/api/v1/admin/routes/{nodeId}", entry.getKey())
                  .with(adminJwt())
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(
                      objectMapper.writeValueAsString(
                          Map.of("routeYaml", entry.getValue(), "enabled", true))))
          .andExpect(status().isOk());
    }

    String el =
        "high = '{\"expr\":\"bean:isHighAmount\"}'; THEN(task_upper, IF(rule.data(high), task_high, task_low));";
    mockMvc
        .perform(
            put("/api/v1/admin/workflows/javaflow/versions/1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    objectMapper.writeValueAsString(
                        Map.of("elChain", el, "enabled", true, "status", "PUBLISHED"))))
        .andExpect(status().isOk());

    // Missing 'amount' rejected by fallback global requestData schema!
    mockMvc
        .perform(
            post("/api/v1/workflows/javaflow/execute")
                .with(jwt().jwt(b -> b.claim("scope", "workflow:javaflow:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest());

    // Valid payload executes JAVA transformer + bean:isHighAmount predicate
    mockMvc
        .perform(
            post("/api/v1/workflows/javaflow/execute")
                .with(jwt().jwt(b -> b.claim("scope", "workflow:javaflow:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amount\": 2500}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enrichedData.customer.name").value("ADA"))
        .andExpect(jsonPath("$.enrichedData.tier").value("HIGH"));
  }
}
