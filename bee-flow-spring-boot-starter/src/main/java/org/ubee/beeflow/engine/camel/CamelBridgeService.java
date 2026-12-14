package org.ubee.beeflow.engine.camel;

import org.ubee.beeflow.engine.imf.ImfContext;
import java.util.Map;
import java.util.Objects;
import org.apache.camel.FluentProducerTemplate;
import org.springframework.stereotype.Service;

/**
 * Sends an {@link ImfContext} to Camel route {@code direct:<nodeId>} and returns the route's
 * resulting body as the enriched-data patch. Camel exceptions propagate unchanged.
 */
@Service
public class CamelBridgeService {

  private final FluentProducerTemplate producer;

  public CamelBridgeService(FluentProducerTemplate producer) {
    this.producer = producer;
  }

  @SuppressWarnings("unchecked")
  public Map<String, Object> send(String nodeId, ImfContext ctx) {
    if (nodeId == null || nodeId.isBlank()) {
      throw new IllegalArgumentException("nodeId must not be blank");
    }
    Objects.requireNonNull(ctx, "ctx must not be null");
    Object body = producer.to("direct:" + nodeId).withBody(ctx).request();
    if (body == null) {
      return Map.of();
    }
    if (!(body instanceof Map)) {
      throw new IllegalStateException("Route direct:" + nodeId
          + " must return a Map body but returned " + body.getClass().getName());
    }
    return (Map<String, Object>) body;
  }
}
