package org.ubee.beeflow.engine.configstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.ubee.beeflow.engine.camel.route.DbCamelRouteLoader;
import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutionException;
import org.ubee.beeflow.engine.orchestration.WorkflowExecutor;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.apache.camel.CamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class HotReloadServiceTest {

  @Autowired private HotReloadService hotReload;
  @Autowired private WorkflowRegistry registry;
  @Autowired private WorkflowExecutor executor;
  @Autowired private DbCamelRouteLoader routeLoader;
  @Autowired private CamelContext camelContext;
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

  private static ImfContext newContext(String workflowId) {
    return ImfContext.create(
        new ImfHeader("tx-1", workflowId, "1", Instant.now(), "caller-1"), Map.of());
  }

  private ImfContext run(String chainId) throws Exception {
    return executor.execute(chainId, newContext(chainId)).get(10, TimeUnit.SECONDS);
  }

  private void assertRunFails(String chainId) {
    ExecutionException ex = assertThrows(ExecutionException.class,
        () -> executor.execute(chainId, newContext(chainId)).get(10, TimeUnit.SECONDS));
    assertThat(ex.getCause()).isInstanceOf(WorkflowExecutionException.class);
  }

  @Test
  void loadsRouteAndWorkflowFromDbAndExecutes() throws Exception {
    routes.save(new CamelRouteDefinition("task_hello", constantRoute("task_hello",
        "{\"hello\":\"world\"}")));
    WorkflowDefinition wf = new WorkflowDefinition("hello", "1", "THEN(task_hello);");
    wf.setJsonSchema("{\"type\": \"object\"}");
    workflows.save(wf);

    hotReload.refresh();

    assertThat(run("hello").getEnrichedData()).containsEntry("hello", "world");
    ActiveWorkflow active = registry.find("hello").orElseThrow();
    assertThat(active.version()).isEqualTo("1");
    assertThat(active.chainId()).isEqualTo("hello");
    assertThat(active.jsonSchema()).contains("object");
    assertThat(camelContext.getRoute("task_hello")).isNotNull();
  }

  @Test
  void updatedRouteYamlIsHotReloaded() throws Exception {
    CamelRouteDefinition route = routes.save(new CamelRouteDefinition("task_hello",
        constantRoute("task_hello", "{\"hello\":\"world\"}")));
    workflows.save(new WorkflowDefinition("hello", "1", "THEN(task_hello);"));
    hotReload.refresh();
    assertThat(run("hello").getEnrichedData()).containsEntry("hello", "world");

    route.setRouteYaml(constantRoute("task_hello", "{\"hello\":\"reloaded\"}"));
    routes.save(route);
    hotReload.refresh();

    assertThat(run("hello").getEnrichedData()).containsEntry("hello", "reloaded");
  }

  @Test
  void disabledWorkflowIsRemoved() throws Exception {
    routes.save(new CamelRouteDefinition("task_hello", constantRoute("task_hello",
        "{\"hello\":\"world\"}")));
    WorkflowDefinition wf = workflows.save(new WorkflowDefinition("hello", "1",
        "THEN(task_hello);"));
    hotReload.refresh();
    run("hello");

    wf.setEnabled(false);
    workflows.save(wf);
    hotReload.refresh();

    assertRunFails("hello");
    assertThat(registry.find("hello")).isEmpty();
  }

  @Test
  void disabledRouteIsUnloaded() {
    CamelRouteDefinition route = routes.save(new CamelRouteDefinition("task_hello",
        constantRoute("task_hello", "{\"hello\":\"world\"}")));
    hotReload.refresh();
    assertThat(camelContext.getRoute("task_hello")).isNotNull();

    route.setEnabled(false);
    routes.save(route);
    hotReload.refresh();

    assertThat(camelContext.getRoute("task_hello")).isNull();
  }

  @Test
  void badRowIsSkippedAndGoodRowStillLoads() throws Exception {
    routes.save(new CamelRouteDefinition("task_bad", "- route: [this is: not valid"));
    routes.save(new CamelRouteDefinition("task_good", constantRoute("task_good",
        "{\"good\":true}")));
    workflows.save(new WorkflowDefinition("bad", "1", "THEN(task_bad);"));
    workflows.save(new WorkflowDefinition("brokenEl", "1", "THEN(task_good"));
    workflows.save(new WorkflowDefinition("good", "1", "THEN(task_good);"));

    hotReload.refresh();

    assertThat(run("good").getEnrichedData()).containsEntry("good", true);
    assertThat(camelContext.getRoute("task_bad")).isNull();
    assertThat(registry.find("bad")).isEmpty();
    assertThat(registry.find("brokenEl")).isEmpty();
  }

  @Test
  void invalidRouteUpdateKeepsPreviousVersionActive() throws Exception {
    CamelRouteDefinition route = routes.save(new CamelRouteDefinition("task_hello",
        constantRoute("task_hello", "{\"hello\":\"world\"}")));
    workflows.save(new WorkflowDefinition("hello", "1", "THEN(task_hello);"));
    hotReload.refresh();

    route.setRouteYaml("- route: [broken");
    routes.save(route);
    hotReload.refresh();

    assertThat(run("hello").getEnrichedData()).containsEntry("hello", "world");
  }

  @Test
  void invalidElUpdateKeepsPreviousChainActive() throws Exception {
    routes.save(new CamelRouteDefinition("task_hello", constantRoute("task_hello",
        "{\"hello\":\"world\"}")));
    WorkflowDefinition wf = workflows.save(new WorkflowDefinition("hello", "1",
        "THEN(task_hello);"));
    hotReload.refresh();

    wf.setElChain("THEN(task_hello, task_missing);");
    workflows.save(wf);
    hotReload.refresh();

    assertThat(run("hello").getEnrichedData()).containsEntry("hello", "world");
    assertThat(registry.find("hello")).isPresent();
  }

  @Test
  void routeWithMismatchedFromUriIsRejected() {
    routes.save(new CamelRouteDefinition("task_hello", constantRoute("task_other",
        "{\"hello\":\"world\"}")));

    hotReload.refresh();

    assertThat(camelContext.getRoute("task_hello")).isNull();
    assertThat(camelContext.getRoutes())
        .noneMatch(r -> r.getEndpoint().getEndpointUri().contains("task_other"));
    assertThrows(IllegalArgumentException.class, () -> routeLoader.load("task_hello",
        constantRoute("task_other", "{}")));
  }

  @Test
  void routeWithForeignIdOrMultipleRoutesIsRejected() {
    String foreignId = """
        - route:
            id: someOtherId
            from:
              uri: direct:task_hello
              steps:
                - setBody:
                    constant: 'x'
        """;
    String twoRoutes = constantRoute("task_hello", "{}") + constantRoute("task_hello2", "{}");

    assertThrows(IllegalArgumentException.class, () -> routeLoader.load("task_hello", foreignId));
    assertThrows(IllegalArgumentException.class, () -> routeLoader.load("task_hello", twoRoutes));
    assertThat(camelContext.getRoute("task_hello")).isNull();
    assertThat(camelContext.getRoute("someOtherId")).isNull();
  }

  @Test
  void latestUpdatedEnabledVersionIsActive() throws Exception {
    routes.save(new CamelRouteDefinition("task_a", constantRoute("task_a", "{\"v\":\"a\"}")));
    routes.save(new CamelRouteDefinition("task_b", constantRoute("task_b", "{\"v\":\"b\"}")));
    WorkflowDefinition v1 = workflows.save(new WorkflowDefinition("multi", "1", "THEN(task_a);"));
    workflows.save(new WorkflowDefinition("multi", "2", "THEN(task_b);"));

    hotReload.refresh();
    assertThat(registry.find("multi").orElseThrow().version()).isEqualTo("2");
    assertThat(run("multi").getEnrichedData()).containsEntry("v", "b");

    v1.setElChain("THEN(task_a);  ");
    workflows.save(v1);
    hotReload.refresh();
    assertThat(registry.find("multi").orElseThrow().version()).isEqualTo("1");
    assertThat(run("multi").getEnrichedData()).containsEntry("v", "a");
  }
}
