package org.ubee.beeflow.engine.configstore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.ubee.beeflow.engine.configstore.entities.CamelRouteDefinition;
import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.entities.MappingDefinition;
import org.ubee.beeflow.engine.configstore.entities.MappingDirection;
import org.ubee.beeflow.engine.configstore.entities.WorkflowDefinition;
import org.ubee.beeflow.engine.configstore.repos.CamelRouteDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.configstore.repos.WorkflowDefinitionRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(BeeFlowTestcontainers.class)
class ConfigStoreRepositoryTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @Autowired private WorkflowDefinitionRepository workflows;
  @Autowired private CamelRouteDefinitionRepository routes;
  @Autowired private MappingDefinitionRepository mappings;
  @Autowired private ExternalCredentialRepository credentials;
  @Autowired private TestEntityManager em;
  @Autowired private JdbcTemplate jdbc;

  @Test
  void flywayCreatedAllConfigTables() {
    Integer count = jdbc.queryForObject(
        "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND "
            + "table_name IN ('workflow_definition','camel_route_definition',"
            + "'mapping_definition','external_credential')",
        Integer.class);
    assertThat(count).isEqualTo(4);
  }

  @Test
  void workflowDefinitionRoundTripsWithJsonSchemaAndUpdatedAt() throws Exception {
    String schema = "{\"type\": \"object\", \"required\": [\"amount\"],"
        + " \"properties\": {\"amount\": {\"type\": \"number\"}}}";
    WorkflowDefinition wf = new WorkflowDefinition("payments", "1", "THEN(a, b)");
    wf.setJsonSchema(schema);
    workflows.saveAndFlush(wf);
    em.clear();

    WorkflowDefinition loaded = workflows.findByWorkflowIdAndVersion("payments", "1").orElseThrow();

    assertThat(loaded.getId()).isNotNull();
    assertThat(loaded.getElChain()).isEqualTo("THEN(a, b)");
    assertThat(loaded.isEnabled()).isTrue();
    assertThat(loaded.getUpdatedAt()).isNotNull();
    assertThat(JSON.readTree(loaded.getJsonSchema())).isEqualTo(JSON.readTree(schema));
    assertThat(workflows.findByWorkflowIdAndVersion("payments", "2")).isEmpty();
  }

  @Test
  void findAllByEnabledTrueExcludesDisabledWorkflows() {
    workflows.save(new WorkflowDefinition("on", "1", "THEN(a)"));
    WorkflowDefinition off = new WorkflowDefinition("off", "1", "THEN(a)");
    off.setEnabled(false);
    workflows.save(off);
    workflows.flush();

    assertThat(workflows.findAllByEnabledTrue())
        .extracting(WorkflowDefinition::getWorkflowId)
        .containsExactly("on");
  }

  @Test
  void duplicateWorkflowIdAndVersionIsRejected() {
    workflows.saveAndFlush(new WorkflowDefinition("dup", "1", "THEN(a)"));

    assertThrows(DataIntegrityViolationException.class,
        () -> workflows.saveAndFlush(new WorkflowDefinition("dup", "1", "THEN(b)")));
  }

  @Test
  void camelRouteDefinitionRoundTripsAndFiltersEnabled() {
    CamelRouteDefinition route = new CamelRouteDefinition("task_http", "- route: {}");
    routes.saveAndFlush(route);
    CamelRouteDefinition off = new CamelRouteDefinition("task_off", "- route: {}");
    off.setEnabled(false);
    routes.saveAndFlush(off);
    em.clear();

    CamelRouteDefinition loaded = routes.findByNodeId("task_http").orElseThrow();
    assertThat(loaded.getRouteYaml()).isEqualTo("- route: {}");
    assertThat(loaded.getUpdatedAt()).isNotNull();
    assertThat(routes.findAllByEnabledTrue())
        .extracting(CamelRouteDefinition::getNodeId)
        .containsExactly("task_http");
  }

  @Test
  void mappingDefinitionPersistsBothDirections() {
    mappings.saveAndFlush(new MappingDefinition("to-core", MappingDirection.TO, "JOLT", "[]"));
    mappings.saveAndFlush(new MappingDefinition("from-core", MappingDirection.FROM, "JOLT", "[]"));
    em.clear();

    MappingDefinition to = mappings.findByMappingId("to-core").orElseThrow();
    assertThat(to.getDirection()).isEqualTo(MappingDirection.TO);
    assertThat(to.getEngine()).isEqualTo("JOLT");
    assertThat(to.getSpec()).isEqualTo("[]");
    assertThat(to.getUpdatedAt()).isNotNull();
    assertThat(mappings.findByMappingId("from-core").orElseThrow().getDirection())
        .isEqualTo(MappingDirection.FROM);
    assertThat(jdbc.queryForObject(
        "SELECT direction FROM mapping_definition WHERE mapping_id = 'from-core'", String.class))
        .isEqualTo("FROM");
  }

  @Test
  void mappingDirectionCheckConstraintRejectsUnknownValue() {
    assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
        "INSERT INTO mapping_definition (mapping_id, direction, engine, spec) "
            + "VALUES ('bad', 'BAD', 'JOLT', '[]')"));
  }

  @Test
  void externalCredentialRoundTrips() {
    credentials.saveAndFlush(new ExternalCredential("core-bank", "ENC(abc123)"));
    em.clear();

    ExternalCredential loaded = credentials.findByAlias("core-bank").orElseThrow();
    assertThat(loaded.getCiphertext()).isEqualTo("ENC(abc123)");
    assertThat(loaded.getUpdatedAt()).isNotNull();
  }
}
