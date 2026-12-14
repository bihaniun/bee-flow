package org.ubee.beeflow.engine.camel.transform;

import org.apache.camel.Exchange;
import org.springframework.stereotype.Component;
import org.ubee.beeflow.engine.imf.ImfContext;

/**
 * Camel-callable bean methods for To/From transforms. Both read header {@code beeflowMappingId},
 * apply {@link MappingService}, and replace the exchange body with the result.
 *
 * <p>On {@link #toTransform}, if the exchange body is an {@link ImfContext}, it is automatically
 * unwrapped via {@link ImfContext#toMap()} so declarative engines such as JOLT can address {@code
 * header}, {@code requestData}, and {@code enrichedData} directly.
 */
@Component
public class MappingTransformProcessors {

  public static final String HEADER_MAPPING_ID = "beeflowMappingId";

  private final MappingService mappingService;

  public MappingTransformProcessors(MappingService mappingService) {
    this.mappingService = mappingService;
  }

  public void toTransform(Exchange exchange) {
    apply(exchange, true);
  }

  public void fromTransform(Exchange exchange) {
    apply(exchange, false);
  }

  private void apply(Exchange exchange, boolean unwrapImfContext) {
    String mappingId = exchange.getIn().getHeader(HEADER_MAPPING_ID, String.class);
    if (mappingId == null || mappingId.isBlank()) {
      throw new IllegalArgumentException(
          "Camel header '" + HEADER_MAPPING_ID + "' is required");
    }
    Object body = exchange.getIn().getBody();
    if (unwrapImfContext && body instanceof ImfContext ctx) {
      body = ctx.toMap();
    }
    Object result = mappingService.apply(mappingId, body);
    exchange.getIn().setBody(result);
  }
}
