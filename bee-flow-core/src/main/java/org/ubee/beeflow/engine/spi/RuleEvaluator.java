package org.ubee.beeflow.engine.spi;

import org.ubee.beeflow.engine.imf.ImfContext;

/**
 * Service Provider Interface for evaluating inter-task boolean rule expressions against an {@link
 * ImfContext}.
 */
public interface RuleEvaluator {

  /**
   * Evaluates {@code expression} against {@code ctx}.
   *
   * @throws IllegalArgumentException if {@code expression} is syntactically invalid
   */
  boolean evaluate(String expression, ImfContext ctx);

  /**
   * Validates {@code expression} syntax without executing it.
   *
   * @throws IllegalArgumentException if {@code expression} is syntactically invalid
   */
  void validate(String expression);
}
