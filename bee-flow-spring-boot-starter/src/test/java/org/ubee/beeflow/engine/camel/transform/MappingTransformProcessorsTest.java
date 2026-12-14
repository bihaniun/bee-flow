package org.ubee.beeflow.engine.camel.transform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.configstore.entities.MappingDefinition;
import org.ubee.beeflow.engine.configstore.entities.MappingDirection;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;

class MappingTransformProcessorsTest {

  @Test
  void toTransformUnwrapsImfContextToCanonicalMapForJolt() throws Exception {
    MappingDefinitionRepository repo = mock(MappingDefinitionRepository.class);
    String joltSpec =
        """
        [
          {
            "operation": "shift",
            "spec": {
              "requestData": {
                "customerId": "id"
              },
              "enrichedData": {
                "scores": {
                  "bureau": "creditScore"
                }
              }
            }
          }
        ]
        """;
    when(repo.findByMappingId("to-core"))
        .thenReturn(Optional.of(new MappingDefinition("to-core", MappingDirection.TO, "JOLT", joltSpec)));

    MappingService mappingService =
        new MappingService(repo, List.of(new JoltMappingEngine(new ObjectMapper())));
    MappingTransformProcessors processors = new MappingTransformProcessors(mappingService);

    ImfContext ctx =
        ImfContext.create(
            new ImfHeader("tx-1", "loan", "1", Instant.now(), "caller"),
            Map.of("customerId", "C-100"));
    ctx.mergeEnriched(Map.of("scores", Map.of("bureau", 750)));

    try (var camel = new DefaultCamelContext()) {
      Exchange exchange = new DefaultExchange(camel);
      exchange.getIn().setHeader(MappingTransformProcessors.HEADER_MAPPING_ID, "to-core");
      exchange.getIn().setBody(ctx);

      processors.toTransform(exchange);

      assertThat(exchange.getIn().getBody()).isEqualTo(Map.of("id", "C-100", "creditScore", 750));
    }
  }
}
