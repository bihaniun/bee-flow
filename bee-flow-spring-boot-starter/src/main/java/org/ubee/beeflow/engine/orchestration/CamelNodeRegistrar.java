package org.ubee.beeflow.engine.orchestration;

import com.yomahub.liteflow.builder.LiteFlowNodeBuilder;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;

/**
 * Registers LiteFlow common nodes backed by {@link CamelGenericNode}. Re-registering an id
 * replaces the LiteFlow node.
 *
 * <p>LiteFlow registers each node class as a Spring bean named after the node id, overriding any
 * existing definition, so ids that clash with a non-node Spring bean are rejected.
 */
@Component
public class CamelNodeRegistrar {

  private final ApplicationContext applicationContext;

  public CamelNodeRegistrar(ApplicationContext applicationContext) {
    this.applicationContext = applicationContext;
  }

  public void register(String nodeId) {
    if (nodeId == null || nodeId.isBlank()) {
      throw new IllegalArgumentException("nodeId must not be blank");
    }
    if (applicationContext.containsBean(nodeId)
        && !applicationContext.isTypeMatch(nodeId, CamelGenericNode.class)) {
      throw new IllegalArgumentException(
          "nodeId '" + nodeId + "' clashes with an existing Spring bean");
    }
    LiteFlowNodeBuilder.createCommonNode()
        .setId(nodeId)
        .setName(nodeId)
        .setClazz(CamelGenericNode.class)
        .build();
  }
}
