package org.ubee.beeflow.engine.spi;

import org.ubee.beeflow.engine.imf.ImfContext;

/**
 * Dedicated allowlisted SPI interface for custom Java workflow condition predicates referenced via
 * {@code bean:<beanName>} in rule expressions.
 */
@FunctionalInterface
public interface ImfPredicate {

  boolean test(ImfContext ctx);
}
