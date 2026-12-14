package org.ubee.beeflow.engine.orchestration;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.ubee.beeflow.engine.imf.ImfContext;
import org.ubee.beeflow.engine.spi.ImfPredicate;
import org.ubee.beeflow.engine.spi.RuleEvaluator;

/**
 * {@link RuleEvaluator} that dispatches {@code bean:<name>} expressions to allowlisted {@link
 * ImfPredicate} beans and delegates all other expressions to a fallback declarative evaluator
 * (typically {@link ImfRuleExpression#evaluator()}).
 */
public class CompositeRuleEvaluator implements RuleEvaluator {

  public static final String BEAN_PREFIX = "bean:";

  private final Map<String, ImfPredicate> predicates;
  private final RuleEvaluator fallback;

  public CompositeRuleEvaluator(Map<String, ImfPredicate> predicates, RuleEvaluator fallback) {
    this.predicates = predicates == null ? Map.of() : Map.copyOf(predicates);
    this.fallback = Objects.requireNonNull(fallback, "fallback must not be null");
  }

  /** Sorted names of all allowlisted {@link ImfPredicate} beans. */
  public List<String> registeredPredicates() {
    return predicates.keySet().stream().sorted().toList();
  }

  @Override
  public boolean evaluate(String expression, ImfContext ctx) {
    if (expression != null && expression.trim().startsWith(BEAN_PREFIX)) {
      return resolvePredicate(expression).test(ctx);
    }
    return fallback.evaluate(expression, ctx);
  }

  @Override
  public void validate(String expression) {
    if (expression != null && expression.trim().startsWith(BEAN_PREFIX)) {
      resolvePredicate(expression);
    } else {
      fallback.validate(expression);
    }
  }

  private ImfPredicate resolvePredicate(String expression) {
    String name = expression.trim().substring(BEAN_PREFIX.length()).trim();
    if (name.isBlank()) {
      throw new IllegalArgumentException("Predicate bean name must not be blank in '" + expression + "'");
    }
    ImfPredicate predicate = predicates.get(name);
    if (predicate == null) {
      throw new IllegalArgumentException(
          "Unknown rule predicate bean '" + name + "'; available: " + registeredPredicates());
    }
    return predicate;
  }
}
