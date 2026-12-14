package org.ubee.beeflow.engine.e2e;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.containing;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.ubee.beeflow.engine.camel.auth.CredentialService;
import org.ubee.beeflow.engine.camel.transform.MappingTransformProcessors;
import org.ubee.beeflow.engine.configstore.HotReloadService;
import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.entities.MappingDefinition;
import org.ubee.beeflow.engine.configstore.entities.MappingDirection;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.orchestration.CamelNodeRegistrar;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import java.util.List;
import java.util.Map;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Vertical slice: loan eligibility — JDBC customer + HTTP bureau (cred + JOLT) + IF branch to
 * core-banking APPROVE or mocked FTP REJECT, invoked via secured API with idempotency.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({BeeFlowTestcontainers.class, LoanWorkflowE2ETest.LoanE2ERoutes.class})
class LoanWorkflowE2ETest {

  private static final String BUREAU_TOKEN = "bureau-secret-token";
  private static final String CUSTOMER_ID = "C-1001";
  private static final String CUSTOMER_NAME = "Ada Lovelace";

  private static final String LOAN_EL =
      """
      eligible = '{"expr":"enrichedData.customer.score >= 700"}';
      THEN(
        WHEN(task_fetchCustomerDb, task_fetchBureauApi),
        IF(rule.data(eligible), task_coreBankingRest, task_ftpRejectNotice)
      );
      """;

  private static final String SCHEMA =
      """
      {
        "type": "object",
        "properties": {
          "customerId": { "type": "string" }
        },
        "required": ["customerId"],
        "additionalProperties": true
      }
      """;

  private static final String FROM_BUREAU_JOLT =
      """
      [
        {
          "operation": "shift",
          "spec": {
            "score": "customer.score"
          }
        }
      ]
      """;

  private static final WireMockServer WIRE_MOCK =
      new WireMockServer(wireMockConfig().dynamicPort());

  static {
    WIRE_MOCK.start();
  }

  @TestConfiguration(proxyBeanMethods = false)
  static class LoanE2ERoutes {
    @Bean
    RouteBuilder loanEligibilityRoutes(MappingTransformProcessors mappingProcessors) {
      int port = WIRE_MOCK.port();
      return new RouteBuilder() {
        @Override
        public void configure() {
          from("direct:task_fetchCustomerDb")
              .process(
                  exchange -> {
                    ImfContext ctx = exchange.getIn().getBody(ImfContext.class);
                    Object id = ctx.getRequestData().get("customerId");
                    exchange.getIn().setBody("SELECT id, name FROM customers WHERE id = '" + id + "'");
                  })
              .to("jdbc:dataSource")
              .process(
                  exchange -> {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> rows = exchange.getIn().getBody(List.class);
                    Map<String, Object> row = rows.getFirst();
                    exchange
                        .getIn()
                        .setBody(
                            Map.of(
                                "customer",
                                Map.of("id", row.get("id"), "name", row.get("name"))));
                  });

          from("direct:task_fetchBureauApi")
              .process(
                  exchange -> {
                    String token =
                        exchange
                            .getContext()
                            .resolvePropertyPlaceholders("{{cred:bureau-prod}}");
                    exchange.getIn().setHeader("Authorization", "Bearer " + token);
                    exchange.getIn().setBody(null);
                  })
              .to("http://localhost:" + port + "/bureau/score")
              .unmarshal()
              .json()
              .setHeader(MappingTransformProcessors.HEADER_MAPPING_ID, constant("from-bureau-score"))
              .bean(mappingProcessors, "fromTransform");

          from("direct:task_coreBankingRest")
              .setBody(constant(null))
              .to("http://localhost:" + port + "/core-banking/decide")
              .unmarshal()
              .json();
        }
      };
    }
  }

  /** DB-seeded YAML: mocked FTP reject + literal {@code {{cred:bureau-prod}}} placeholder. */
  private static final String FTP_REJECT_ROUTE_YAML =
      """
      - route:
          from:
            uri: direct:task_ftpRejectNotice
            steps:
              - setBody:
                  constant: '{"decision":"REJECT","channel":"ftp","resolvedCred":"{{cred:bureau-prod}}"}'
              - unmarshal:
                  json: {}
      """;

  @Autowired private MockMvc mockMvc;
  @Autowired private HotReloadService hotReload;
  @Autowired private CamelNodeRegistrar registrar;
  @Autowired private CamelContext camelContext;
  @Autowired private WorkflowDefinitionRepository workflows;
  @Autowired private CamelRouteDefinitionRepository routes;
  @Autowired private MappingDefinitionRepository mappings;
  @Autowired private ExternalCredentialRepository credentials;
  @Autowired private CredentialService credentialService;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private StringRedisTemplate redis;

  @AfterAll
  static void stopWireMock() {
    WIRE_MOCK.stop();
  }

  @BeforeEach
  void setUp() {
    resetConfigStore();
    seedCustomersAndLoanWorkflow();
  }

  @AfterEach
  void tearDown() {
    resetConfigStore();
  }

  private void resetConfigStore() {
    workflows.deleteAll();
    routes.deleteAll();
    mappings.deleteAll();
    credentials.deleteAll();
    hotReload.refresh();
    WIRE_MOCK.resetAll();
    var keys = redis.keys("idem:*");
    if (keys != null && !keys.isEmpty()) {
      redis.delete(keys);
    }
  }

  private void seedCustomersAndLoanWorkflow() {
    jdbc.execute(
        """
        CREATE TABLE IF NOT EXISTS customers (
          id   VARCHAR(64) PRIMARY KEY,
          name VARCHAR(128) NOT NULL
        )
        """);
    jdbc.update("DELETE FROM customers WHERE id = ?", CUSTOMER_ID);
    jdbc.update("INSERT INTO customers (id, name) VALUES (?, ?)", CUSTOMER_ID, CUSTOMER_NAME);

    mappings.saveAndFlush(
        new MappingDefinition("from-bureau-score", MappingDirection.FROM, "JOLT", FROM_BUREAU_JOLT));
    credentials.saveAndFlush(
        new ExternalCredential("bureau-prod", credentialService.encrypt(BUREAU_TOKEN)));

    // Reject branch loaded from config store (YAML + {{cred:}}), not Java RouteBuilder.
    routes.save(new CamelRouteDefinition("task_ftpRejectNotice", FTP_REJECT_ROUTE_YAML));

    WorkflowDefinition wf = new WorkflowDefinition("loan", "1", LOAN_EL);
    wf.setJsonSchema(SCHEMA);
    workflows.save(wf);

    for (String nodeId :
        new String[] {"task_fetchCustomerDb", "task_fetchBureauApi", "task_coreBankingRest"}) {
      registrar.register(nodeId);
    }
    hotReload.refresh();

    assertThat(camelContext.getRoute("task_ftpRejectNotice"))
        .as("ftpReject must be loaded from DB YAML via HotReload")
        .isNotNull();
    assertThat(camelContext.getRoute("task_ftpRejectNotice").getEndpoint().getEndpointUri())
        .contains("task_ftpRejectNotice");
  }

  private static RequestPostProcessor loanJwt() {
    return jwt().jwt(builder -> builder.subject("loan-client").claim("scope", "workflow:loan:execute"));
  }

  private void stubBureauScore(int score) {
    WIRE_MOCK.stubFor(
        get(urlEqualTo("/bureau/score"))
            .withHeader("Authorization", equalTo("Bearer " + BUREAU_TOKEN))
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"score\":" + score + "}")));
  }

  private void stubCoreBankingApprove() {
    WIRE_MOCK.stubFor(
        WireMock.post(urlEqualTo("/core-banking/decide"))
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"decision\":\"APPROVE\"}")));
    // Also accept GET if Camel http defaults to GET with null body
    WIRE_MOCK.stubFor(
        get(urlEqualTo("/core-banking/decide"))
            .willReturn(
                aResponse()
                    .withHeader("Content-Type", "application/json")
                    .withBody("{\"decision\":\"APPROVE\"}")));
  }

  @Test
  void highScoreApprovesWithAuditAndIdempotency() throws Exception {
    stubBureauScore(720);
    stubCoreBankingApprove();

    MvcResult first =
        mockMvc
            .perform(
                post("/api/v1/workflows/loan/execute")
                    .with(loanJwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", "loan-key-1")
                    .header("X-Caller-Id", "loan-caller")
                    .content("{\"customerId\":\"" + CUSTOMER_ID + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enrichedData.customer.id").value(CUSTOMER_ID))
            .andExpect(jsonPath("$.enrichedData.customer.name").value(CUSTOMER_NAME))
            .andExpect(jsonPath("$.enrichedData.customer.score").value(720))
            .andExpect(jsonPath("$.enrichedData.decision").value("APPROVE"))
            .andExpect(jsonPath("$.auditTrail").isArray())
            .andExpect(jsonPath("$.auditTrail.length()").value(org.hamcrest.Matchers.greaterThan(0)))
            .andReturn();

    String firstBody = first.getResponse().getContentAsString();
    assertThat(firstBody)
        .contains("task_fetchCustomerDb")
        .contains("task_fetchBureauApi")
        .contains("\"nodeId\":\"rule\"");

    WIRE_MOCK.verify(1, getRequestedFor(urlEqualTo("/bureau/score"))
        .withHeader("Authorization", containing(BUREAU_TOKEN)));
    int coreCallsAfterFirst =
        WIRE_MOCK.findAll(getRequestedFor(urlEqualTo("/core-banking/decide"))).size()
            + WIRE_MOCK.findAll(postRequestedFor(urlEqualTo("/core-banking/decide"))).size();
    assertThat(coreCallsAfterFirst).isEqualTo(1);

    MvcResult second =
        mockMvc
            .perform(
                post("/api/v1/workflows/loan/execute")
                    .with(loanJwt())
                    .contentType(MediaType.APPLICATION_JSON)
                    .header("Idempotency-Key", "loan-key-1")
                    .header("X-Caller-Id", "loan-caller")
                    .content("{\"customerId\":\"" + CUSTOMER_ID + "\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enrichedData.decision").value("APPROVE"))
            .andReturn();

    assertThat(second.getResponse().getContentAsString()).isEqualTo(firstBody);
    int coreCallsAfterSecond =
        WIRE_MOCK.findAll(getRequestedFor(urlEqualTo("/core-banking/decide"))).size()
            + WIRE_MOCK.findAll(postRequestedFor(urlEqualTo("/core-banking/decide"))).size();
    assertThat(coreCallsAfterSecond).isEqualTo(1);
  }

  @Test
  void lowScoreRejectsViaFtpMock() throws Exception {
    stubBureauScore(600);

    mockMvc
        .perform(
            post("/api/v1/workflows/loan/execute")
                .with(loanJwt())
                .contentType(MediaType.APPLICATION_JSON)
                .header("Idempotency-Key", "loan-key-low")
                .content("{\"customerId\":\"" + CUSTOMER_ID + "\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.enrichedData.customer.score").value(600))
        .andExpect(jsonPath("$.enrichedData.decision").value("REJECT"))
        .andExpect(jsonPath("$.enrichedData.channel").value("ftp"))
        .andExpect(jsonPath("$.enrichedData.resolvedCred").value(BUREAU_TOKEN))
        .andExpect(jsonPath("$.auditTrail").isArray());

    WIRE_MOCK.verify(
        1,
        getRequestedFor(urlEqualTo("/bureau/score"))
            .withHeader("Authorization", containing(BUREAU_TOKEN)));
  }
}
