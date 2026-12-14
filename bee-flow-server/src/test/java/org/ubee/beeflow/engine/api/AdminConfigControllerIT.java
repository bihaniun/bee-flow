package org.ubee.beeflow.engine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.WorkflowRegistry;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowExecutionAuditRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowRevisionRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(BeeFlowTestcontainers.class)
class AdminConfigControllerIT {

  private static final String WORKFLOW_ID = "adminpub";
  private static final String NODE_ID = "task_adminpub";
  private static final String ROUTE_YAML =
      """
      - route:
          from:
            uri: direct:%s
            steps:
              - setBody:
                  constant: '{"published":true}'
              - unmarshal:
                  json: {}
      """.formatted(NODE_ID);

  @Autowired private MockMvc mockMvc;
  @Autowired private HotReloadService hotReload;
  @Autowired private WorkflowRegistry registry;
  @Autowired private WorkflowDefinitionRepository workflows;
  @Autowired private WorkflowRevisionRepository revisions;
  @Autowired private CamelRouteDefinitionRepository routes;
  @Autowired private MappingDefinitionRepository mappings;
  @Autowired private ExternalCredentialRepository credentials;
  @Autowired private WorkflowExecutionAuditRepository executions;

  @Value("${beeflow.security.jwt.hmac-secret}")
  private String hmacSecret;

  @BeforeEach
  @AfterEach
  void cleanConfigStore() {
    workflows.deleteAll();
    revisions.deleteAll();
    routes.deleteAll();
    mappings.deleteAll();
    credentials.deleteAll();
    executions.deleteAll();
    hotReload.refresh();
  }

  private static RequestPostProcessor adminJwt() {
    return jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN"));
  }

  private static RequestPostProcessor nonAdminJwt() {
    return jwt().jwt(builder -> builder.claim("scope", "workflow:hello:execute"));
  }

  /** Real HS256 Bearer token; exercises JwtDecoder + roles→ROLE_ADMIN converter. */
  private String signedAdminBearerToken() {
    byte[] secret = hmacSecret.getBytes(StandardCharsets.UTF_8);
    NimbusJwtEncoder encoder = new NimbusJwtEncoder(new ImmutableSecret<>(secret));
    Instant now = Instant.now();
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .subject("admin-user")
            .issuedAt(now)
            .expiresAt(now.plusSeconds(3600))
            .claim("roles", List.of("ADMIN"))
            .build();
    return encoder
        .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
        .getTokenValue();
  }

  @Test
  void blankElChainReturns400() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"elChain\":\"  \",\"enabled\":true}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.message").value(containsString("elChain")));

    assertThat(workflows.findByWorkflowIdAndVersion(WORKFLOW_ID, "1")).isEmpty();
  }

  @Test
  void nonAdminPutReturns403() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "1")
                .with(nonAdminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"elChain\":\"THEN(" + NODE_ID + ");\",\"enabled\":true}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void unauthenticatedPutReturns401() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"elChain\":\"THEN(" + NODE_ID + ");\",\"enabled\":true}"))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void rolesClaimAdminJwtCanPutViaBearerToken() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", NODE_ID)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + signedAdminBearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"routeYaml":%s,"enabled":true}
                    """.formatted(jsonString(ROUTE_YAML))))
        .andExpect(status().isOk());

    assertThat(routes.findByNodeId(NODE_ID)).isPresent();
  }

  @Test
  void adminCanPublishWorkflowAndRouteThenExecute() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", NODE_ID)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"routeYaml":%s,"enabled":true}
                    """.formatted(jsonString(ROUTE_YAML))))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    """
                    {"elChain":"THEN(%s);","enabled":true}
                    """.formatted(NODE_ID)))
        .andExpect(status().isOk());

    assertThat(registry.find(WORKFLOW_ID)).isPresent();
    assertThat(routes.findByNodeId(NODE_ID)).isPresent();

    mockMvc
        .perform(
            post("/api/v1/workflows/{workflowId}/execute", WORKFLOW_ID)
                .with(
                    jwt()
                        .jwt(
                            builder ->
                                builder.claim("scope", "workflow:" + WORKFLOW_ID + ":execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enrichedData.published").value(true));
  }

  @Test
  void getWorkflowAfterPutReturnsDetailWithElChain() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"elChain\":\"THEN(task_x);\",\"enabled\":true}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "1")
                .with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.workflowId").value(WORKFLOW_ID))
        .andExpect(jsonPath("$.elChain").value("THEN(task_x);"))
        .andExpect(jsonPath("$.enabled").value(true));

    mockMvc
        .perform(get("/api/v1/admin/workflows").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].workflowId").value(WORKFLOW_ID));
  }

  @Test
  void getMissingWorkflowReturns404() throws Exception {
    mockMvc
        .perform(
            get("/api/v1/admin/workflows/{workflowId}/versions/{version}", "missing", "1")
                .with(adminJwt()))
        .andExpect(status().isNotFound());
  }

  @Test
  void compileUiModelReturnsElWithoutPersisting() throws Exception {
    String body =
        """
        {"uiModel":{"stages":[
          {"type":"serial","tasks":[{"nodeId":"task_a","type":"integration"}]},
          {"type":"matrix","rows":[
            {"path":"enrichedData.scores.a","op":"gte","value":10,"goto":"task_b"},
            {"op":"default","goto":"task_c"}
          ]}
        ]}}
        """;

    mockMvc
        .perform(
            post(
                    "/api/v1/admin/workflows/{workflowId}/versions/{version}/compile",
                    WORKFLOW_ID,
                    "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.errors").isEmpty())
        .andExpect(jsonPath("$.elChain").value(containsString("THEN(")))
        .andExpect(jsonPath("$.elChain").value(containsString("IF(rule.data")));

    assertThat(workflows.findByWorkflowIdAndVersion(WORKFLOW_ID, "1")).isEmpty();
  }

  @Test
  void putWithUiModelCompilesAndStores() throws Exception {
    String body =
        """
        {"enabled":true,"uiModel":{"stages":[
          {"type":"serial","tasks":[{"nodeId":"task_hello","type":"integration"}]}
        ]}}
        """;

    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "2")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "2")
                .with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.elChain").value("THEN(task_hello)"))
        .andExpect(jsonPath("$.uiModel").isNotEmpty());
  }

  @Test
  void credentialsListNeverExposesCiphertext() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/credentials/{alias}", "bureau-prod")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plaintext\":\"super-secret\",\"metadata\":\"{\\\"type\\\":\\\"apiKey\\\"}\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/v1/admin/credentials").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].alias").value("bureau-prod"))
        .andExpect(jsonPath("$[0].ciphertext").doesNotExist())
        .andExpect(jsonPath("$[0].plaintext").doesNotExist());
  }

  @Test
  void credentialUsedByScansRouteYaml() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/credentials/{alias}", "api-key")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plaintext\":\"x\"}"))
        .andExpect(status().isOk());

    String yaml =
        """
        - route:
            from:
              uri: direct:task_with_cred
              steps:
                - setHeader:
                    name: Authorization
                    constant: "{{cred:api-key}}"
        """;

    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", "task_with_cred")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"routeYaml\":" + jsonString(yaml) + ",\"enabled\":true}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(get("/api/v1/admin/credentials/{alias}/used-by", "api-key").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.nodeIds[0]").value("task_with_cred"));

    mockMvc
        .perform(get("/api/v1/admin/credentials").with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].usedBy[0]").value("task_with_cred"));
  }

  @Test
  void invalidRouteYamlReturns400AndDoesNotPersist() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", "task_bad")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"routeYaml\":\"not: valid: [yaml\",\"enabled\":true}"))
        .andExpect(status().isBadRequest());

    assertThat(routes.findByNodeId("task_bad")).isEmpty();
  }

  @Test
  void invalidJoltMappingReturns400AndDoesNotPersist() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/mappings/{mappingId}", "bad-map")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"direction\":\"TO\",\"engine\":\"JOLT\",\"spec\":\"not-json\"}"))
        .andExpect(status().isBadRequest());

    assertThat(mappings.findByMappingId("bad-map")).isEmpty();
  }

  @Test
  void rotatingCredentialReloadsReferencingRouteImmediately() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/credentials/{alias}", "rot-secret")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plaintext\":\"secret-v1\"}"))
        .andExpect(status().isOk());

    String yaml =
        """
        - route:
            from:
              uri: direct:task_rot
              steps:
                - setBody:
                    constant: '{"secret":"{{cred:rot-secret}}"}'
                - unmarshal:
                    json: {}
        """;
    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", "task_rot")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"routeYaml\":" + jsonString(yaml) + ",\"enabled\":true}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", "rot_wf", "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"elChain\":\"THEN(task_rot);\",\"enabled\":true}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/v1/workflows/{workflowId}/execute", "rot_wf")
                .with(jwt().jwt(b -> b.claim("scope", "workflow:rot_wf:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enrichedData.secret").value("secret-v1"));

    // Rotate credential; route must reload with secret-v2 without re-saving the route
    Thread.sleep(15);
    mockMvc
        .perform(
            put("/api/v1/admin/credentials/{alias}", "rot-secret")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"plaintext\":\"secret-v2\"}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/v1/workflows/{workflowId}/execute", "rot_wf")
                .with(jwt().jwt(b -> b.claim("scope", "workflow:rot_wf:execute")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enrichedData.secret").value("secret-v2"));
  }

  @Test
  void executionHistoryPersistsAndQueriesAuditTrail() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", NODE_ID)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"routeYaml\":" + jsonString(ROUTE_YAML) + ",\"enabled\":true}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", WORKFLOW_ID, "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"elChain\":\"THEN(" + NODE_ID + ");\",\"enabled\":true}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            post("/api/v1/workflows/{workflowId}/execute", WORKFLOW_ID)
                .with(
                    jwt()
                        .jwt(b -> b.claim("scope", "workflow:" + WORKFLOW_ID + ":execute")))
                .header("X-Caller-Id", "audit-caller")
                .header("X-Transaction-Id", "tx-audit-42")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/admin/executions")
                .param("workflowId", WORKFLOW_ID)
                .param("status", "SUCCESS")
                .with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.totalElements").value(1))
        .andExpect(jsonPath("$.items[0].transactionId").value("tx-audit-42"))
        .andExpect(jsonPath("$.items[0].callerId").value("audit-caller"))
        .andExpect(jsonPath("$.items[0].status").value("SUCCESS"));

    Long auditId = executions.findByTransactionId("tx-audit-42").orElseThrow().getId();
    mockMvc
        .perform(get("/api/v1/admin/executions/{id}", auditId).with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.transactionId").value("tx-audit-42"))
        .andExpect(jsonPath("$.auditTrail[0].nodeId").value(NODE_ID))
        .andExpect(jsonPath("$.auditTrail[0].status").value("OK"));
  }

  @Test
  void draftWorkflowNotActiveUntilPublishedAndCanRollbackRevisions() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", NODE_ID)
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"routeYaml\":" + jsonString(ROUTE_YAML) + ",\"enabled\":true}"))
        .andExpect(status().isOk());

    // Save DRAFT rev 1: must NOT appear in active WorkflowRegistry
    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", "draftwf", "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"elChain\":\"THEN(" + NODE_ID + ");\",\"enabled\":true,\"status\":\"DRAFT\"}"))
        .andExpect(status().isOk());
    assertThat(registry.find("draftwf")).isEmpty();

    // Promote DRAFT -> PUBLISHED (rev 2): now active
    mockMvc
        .perform(
            post("/api/v1/admin/workflows/{workflowId}/versions/{version}/publish", "draftwf", "1")
                .with(adminJwt()))
        .andExpect(status().isOk());
    assertThat(registry.find("draftwf")).isPresent();

    // Publish a new EL (rev 3)
    mockMvc
        .perform(
            put("/api/v1/admin/workflows/{workflowId}/versions/{version}", "draftwf", "1")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"elChain\":\"THEN(" + NODE_ID + ", " + NODE_ID + ");\",\"enabled\":true}"))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/admin/workflows/{workflowId}/versions/{version}/revisions", "draftwf", "1")
                .with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.length()").value(3))
        .andExpect(jsonPath("$[0].revisionNo").value(3));

    // Rollback to revision 2
    mockMvc
        .perform(
            post(
                    "/api/v1/admin/workflows/{workflowId}/versions/{version}/rollback/{rev}",
                    "draftwf",
                    "1",
                    2)
                .with(adminJwt()))
        .andExpect(status().isOk());

    mockMvc
        .perform(
            get("/api/v1/admin/workflows/{workflowId}/versions/{version}", "draftwf", "1")
                .with(adminJwt()))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.elChain").value("THEN(" + NODE_ID + ");"))
        .andExpect(jsonPath("$.status").value("PUBLISHED"));
  }

  @Test
  void beanValidationReturnsRfc7807ProblemDetail() throws Exception {
    mockMvc
        .perform(
            put("/api/v1/admin/routes/{nodeId}", "task_blank")
                .with(adminJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"routeYaml\":\"   \",\"enabled\":true}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Validation Failed"))
        .andExpect(jsonPath("$.detail").value(containsString("routeYaml")))
        .andExpect(jsonPath("$.message").value(containsString("routeYaml")));
  }

  private static String jsonString(String raw) {
    return "\"" + raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
  }
}
