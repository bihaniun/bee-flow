package org.ubee.beeflow.engine.orchestration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.imf.ImfHeader;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ImfRuleExpressionTest {

  private ImfContext ctx;

  @BeforeEach
  void setUp() {
    ImfHeader header = new ImfHeader("tx-1", "wf-1", "1", Instant.now(), "caller-1");
    ctx = ImfContext.create(header, Map.of("channel", "web", "amount", 42));
    ctx.mergeEnriched(Map.of(
        "customer", Map.of(
            "score", 720,
            "income", 1234.5d,
            "accounts", 3L,
            "tier", "gold",
            "active", true),
        "flag", false));
  }

  private boolean eval(String expr) {
    return ImfRuleExpression.parse(expr).evaluate(ctx);
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "enrichedData.customer.score >= 700   | true",
      "enrichedData.customer.score >= 720   | true",
      "enrichedData.customer.score > 720    | false",
      "enrichedData.customer.score < 721    | true",
      "enrichedData.customer.score <= 719   | false",
      "enrichedData.customer.score == 720   | true",
      "enrichedData.customer.score == 720.0 | true",
      "enrichedData.customer.score != 720   | false",
      "enrichedData.customer.score > -1     | true",
      "enrichedData.customer.income > 1234  | true",
      "enrichedData.customer.income == 1234.50 | true",
      "enrichedData.customer.accounts >= 3  | true",
      "requestData.amount < 100             | true",
  })
  void numericComparisons(String expr, boolean expected) {
    assertThat(eval(expr)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "enrichedData.customer.tier == 'gold'   | true",
      "enrichedData.customer.tier == \"gold\" | true",
      "enrichedData.customer.tier != 'gold'   | false",
      "enrichedData.customer.tier == 'silver' | false",
      "requestData.channel == 'web'           | true",
      "enrichedData.customer.score == '720'   | false",
  })
  void stringEquality(String expr, boolean expected) {
    assertThat(eval(expr)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "enrichedData.customer.active == true | true",
      "enrichedData.customer.active != true | false",
      "enrichedData.flag == false           | true",
      "enrichedData.flag == true            | false",
  })
  void booleanEquality(String expr, boolean expected) {
    assertThat(eval(expr)).isEqualTo(expected);
  }

  @ParameterizedTest
  @CsvSource(delimiter = '|', value = {
      "enrichedData.missing == null         | true",
      "enrichedData.missing != null         | false",
      "enrichedData.customer.tier == null   | false",
      "enrichedData.customer.tier != null   | true",
  })
  void nullChecks(String expr, boolean expected) {
    assertThat(eval(expr)).isEqualTo(expected);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "enrichedData.missing.score >= 700",
      "enrichedData.customer.score.deeper >= 700",
      "enrichedData.customer.nope == 'x'",
      "requestData.nope > 0",
  })
  void missingPathIsFalse(String expr) {
    assertThat(eval(expr)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "enrichedData.customer.tier > 'a'",
      "enrichedData.customer.tier >= 1",
      "enrichedData.customer.active < 5",
  })
  void orderingOnNonNumbersIsFalse(String expr) {
    assertThat(eval(expr)).isFalse();
  }

  @ParameterizedTest
  @CsvSource(delimiter = ';', value = {
      "enrichedData.customer.score >= 700 && requestData.amount > 1           ; true",
      "enrichedData.customer.score >= 800 && requestData.amount > 1           ; false",
      "enrichedData.customer.score >= 800 || requestData.channel == 'web'     ; true",
      "!(enrichedData.customer.score < 700)                                   ; true",
      "(enrichedData.customer.tier == 'silver' || enrichedData.customer.tier == 'gold') && enrichedData.customer.active == true ; true",
      "!enrichedData.flag == true                                             ; true",
      "!enrichedData.customer.active == true                                  ; false",
  })
  void compoundBooleanExpressions(String expr, boolean expected) {
    assertThat(eval(expr)).isEqualTo(expected);
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "",
      "   ",
      "headers.x == 1",
      "enrichedData == 1",
      "enrichedData. == 1",
      "enrichedData.customer.score",
      "enrichedData.customer.score =~ 1",
      "enrichedData.customer.score >=",
      "enrichedData.customer.score >= 700 extra",
      "(enrichedData.customer.score >= 700",
      "enrichedData.customer.score >= 700 &&",
      "enrichedData.customer.tier == 'unterminated",
      "enrichedData.customer.tier == maybe",
  })
  void malformedExpressionsThrow(String expr) {
    assertThatThrownBy(() -> ImfRuleExpression.parse(expr))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(expr);
  }
}
