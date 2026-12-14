package org.ubee.beeflow.engine.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import org.ubee.beeflow.engine.spi.ImfPredicate;

class CompositeRuleEvaluatorTest {

  private final CompositeRuleEvaluator evaluator =
      new CompositeRuleEvaluator(
          Map.of(
              "highValue",
              (ImfPredicate)
                  ctx -> {
                    Object amt = ctx.getRequestData().get("amount");
                    return amt instanceof Number n && n.doubleValue() >= 10_000;
                  }),
          ImfRuleExpression.evaluator());

  @Test
  void evaluatesAllowlistedJavaPredicateAndFallsBackToImfRuleExpression() {
    ImfContext ctx =
        ImfContext.create(
            new ImfHeader("tx-1", "loan", "1", Instant.now(), "caller"),
            Map.of("amount", 15_000));
    ctx.mergeEnriched(Map.of("scores", Map.of("bureau", 720)));

    assertThat(evaluator.registeredPredicates()).containsExactly("highValue");
    assertThat(evaluator.evaluate("bean:highValue", ctx)).isTrue();
    assertThat(evaluator.evaluate("enrichedData.scores.bureau >= 700", ctx)).isTrue();
    assertThat(evaluator.evaluate("enrichedData.scores.bureau >= 800", ctx)).isFalse();
  }

  @Test
  void validatesBothBeanAndDeclarativeExpressions() {
    evaluator.validate("bean:highValue");
    evaluator.validate("enrichedData.scores.bureau >= 700");

    assertThatThrownBy(() -> evaluator.validate("bean:doesNotExist"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("doesNotExist");
    assertThatThrownBy(() -> evaluator.validate("bean:"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> evaluator.validate("bad expr"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
