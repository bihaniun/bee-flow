package org.ubee.beeflow.engine.orchestration;

import com.yomahub.liteflow.core.NodeComponent;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.ubee.beeflow.engine.camel.CamelBridgeService;
import org.ubee.beeflow.engine.configstore.ImfSchemaRegistry;
import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.security.JsonSchemaValidationService;

/**
 * The single reusable LiteFlow node: runs Camel route {@code direct:<nodeId>} for whatever node id
 * it is registered under and merges the result into {@link ImfContext#mergeEnriched}.
 *
 * <p>Not annotated as a component on purpose — instances are registered per node id through
 * {@link CamelNodeRegistrar}, and LiteFlow creates each one as a Spring bean (so constructor
 * injection applies).
 */
public class CamelGenericNode extends NodeComponent {

  private final CamelBridgeService bridge;
  private final ImfSchemaRegistry imfSchemaRegistry;
  private final JsonSchemaValidationService schemaValidationService;
  private final boolean validateEnriched;

  public CamelGenericNode(CamelBridgeService bridge) {
    this(bridge, null, null, false);
  }

  @Autowired
  public CamelGenericNode(
      CamelBridgeService bridge,
      ImfSchemaRegistry imfSchemaRegistry,
      JsonSchemaValidationService schemaValidationService,
      @Value("${beeflow.imf.validate-enriched:false}") boolean validateEnriched) {
    this.bridge = bridge;
    this.imfSchemaRegistry = imfSchemaRegistry;
    this.schemaValidationService = schemaValidationService;
    this.validateEnriched = validateEnriched;
  }

  @Override
  public void process() {
    String nodeId = getNodeId();
    ImfContext ctx = getContextBean(ImfContext.class);
    long start = System.nanoTime();
    try {
      Map<String, Object> patch = bridge.send(nodeId, ctx);
      if (validateEnriched && imfSchemaRegistry != null && schemaValidationService != null) {
        imfSchemaRegistry
            .get()
            .filter(active -> active.compiledEnrichedPatchSchema() != null)
            .ifPresent(
                active ->
                    schemaValidationService.validateCompiled(
                        active.compiledEnrichedPatchSchema(), patch));
      }
      ctx.mergeEnriched(patch);
    } catch (RuntimeException e) {
      ctx.appendAudit(new AuditEntry(nodeId, "FAILED", elapsedMs(start), rootMessage(e)));
      throw e;
    }
    ctx.appendAudit(new AuditEntry(nodeId, "OK", elapsedMs(start), null));
  }

  /** Camel wraps route failures in a generic exchange exception; the root cause is what matters. */
  private static String rootMessage(Throwable t) {
    Throwable root = t;
    while (root.getCause() != null && root.getCause() != root) {
      root = root.getCause();
    }
    return root.getMessage() != null ? root.getMessage() : root.getClass().getName();
  }

  private static long elapsedMs(long startNanos) {
    return (System.nanoTime() - startNanos) / 1_000_000;
  }
}
