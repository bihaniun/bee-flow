package org.ubee.beeflow.engine.camel.transform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.ubee.beeflow.engine.configstore.entities.MappingDefinition;
import org.ubee.beeflow.engine.configstore.entities.MappingDirection;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import java.util.Map;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class MappingServiceTest {

  private static final String SHIFT_SPEC =
      """
      [
        {
          "operation": "shift",
          "spec": {
            "customerId": "customer.id"
          }
        }
      ]
      """;

  @Autowired private MappingService mappingService;
  @Autowired private MappingTransformProcessors processors;
  @Autowired private MappingDefinitionRepository mappings;

  @BeforeEach
  void cleanMappings() {
    mappings.deleteAll();
  }

  @Test
  void applyTransformsByMappingId() {
    mappings.saveAndFlush(
        new MappingDefinition("to-customer", MappingDirection.TO, "JOLT", SHIFT_SPEC));

    Object result = mappingService.apply("to-customer", Map.of("customerId", 1));

    @SuppressWarnings("unchecked")
    Map<String, Object> out = (Map<String, Object>) result;
    @SuppressWarnings("unchecked")
    Map<String, Object> customer = (Map<String, Object>) out.get("customer");
    assertThat(customer.get("id")).isEqualTo(1);
  }

  @Test
  void applyUnknownMappingIdThrows() {
    assertThrows(
        IllegalArgumentException.class,
        () -> mappingService.apply("missing", Map.of("customerId", 1)));
  }

  @Test
  void applyNonJoltEngineThrows() {
    mappings.saveAndFlush(
        new MappingDefinition("scripted", MappingDirection.TO, "JSONATA", SHIFT_SPEC));

    assertThrows(
        IllegalArgumentException.class,
        () -> mappingService.apply("scripted", Map.of("customerId", 1)));
  }

  @Test
  void toTransformReadsHeaderAndSetsBody() throws Exception {
    mappings.saveAndFlush(
        new MappingDefinition("to-customer", MappingDirection.TO, "JOLT", SHIFT_SPEC));

    try (DefaultCamelContext ctx = new DefaultCamelContext()) {
      Exchange exchange = new DefaultExchange(ctx);
      exchange.getIn().setHeader("beeflowMappingId", "to-customer");
      exchange.getIn().setBody(Map.of("customerId", 1));

      processors.toTransform(exchange);

      @SuppressWarnings("unchecked")
      Map<String, Object> out = (Map<String, Object>) exchange.getIn().getBody();
      @SuppressWarnings("unchecked")
      Map<String, Object> customer = (Map<String, Object>) out.get("customer");
      assertThat(customer.get("id")).isEqualTo(1);
    }
  }

  @Test
  void fromTransformReadsHeaderAndSetsBody() throws Exception {
    mappings.saveAndFlush(
        new MappingDefinition("from-customer", MappingDirection.FROM, "JOLT", SHIFT_SPEC));

    try (DefaultCamelContext ctx = new DefaultCamelContext()) {
      Exchange exchange = new DefaultExchange(ctx);
      exchange.getIn().setHeader("beeflowMappingId", "from-customer");
      exchange.getIn().setBody(Map.of("customerId", 1));

      processors.fromTransform(exchange);

      @SuppressWarnings("unchecked")
      Map<String, Object> out = (Map<String, Object>) exchange.getIn().getBody();
      @SuppressWarnings("unchecked")
      Map<String, Object> customer = (Map<String, Object>) out.get("customer");
      assertThat(customer.get("id")).isEqualTo(1);
    }
  }

  @Test
  void toTransformMissingHeaderThrows() throws Exception {
    try (DefaultCamelContext ctx = new DefaultCamelContext()) {
      Exchange exchange = new DefaultExchange(ctx);
      exchange.getIn().setBody(Map.of("customerId", 1));

      assertThrows(IllegalArgumentException.class, () -> processors.toTransform(exchange));
    }
  }
}
