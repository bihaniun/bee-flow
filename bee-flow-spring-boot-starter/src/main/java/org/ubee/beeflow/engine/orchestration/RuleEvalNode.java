package org.ubee.beeflow.engine.orchestration;

import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.spi.RuleEvaluator;
import com.yomahub.liteflow.annotation.LiteflowComponent;
import com.yomahub.liteflow.core.NodeBooleanComponent;
import java.util.Map;

/**
 * IF-condition node evaluating a rule expression via the active {@link RuleEvaluator} SPI, supplied
 * per usage through LiteFlow component data, e.g. {@code IF(rule.data(eligible), a, b)} with {@code
 * eligible = '{"expr":"enrichedData.customer.score >= 700"}'}.
 */
@LiteflowComponent("rule")
public class RuleEvalNode extends NodeBooleanComponent {

  private final RuleEvaluator ruleEvaluator;

  public RuleEvalNode(RuleEvaluator ruleEvaluator) {
    this.ruleEvaluator = ruleEvaluator;
  }

  @Override
  public boolean processBoolean() {
    String expr = readExpr();
    ImfContext ctx = getContextBean(ImfContext.class);
    long start = System.nanoTime();
    boolean result = ruleEvaluator.evaluate(expr, ctx);
    long latencyMs = (System.nanoTime() - start) / 1_000_000;
    ctx.appendAudit(new AuditEntry(getNodeId(), result ? "TRUE" : "FALSE", latencyMs, expr));
    return result;
  }

  private String readExpr() {
    Map<?, ?> data = getCmpData(Map.class);
    Object expr = data == null ? null : data.get("expr");
    if (!(expr instanceof String s) || s.isBlank()) {
      throw new IllegalArgumentException(
          "rule node requires component data {\"expr\": \"...\"}, got: " + data);
    }
    return s;
  }
}
