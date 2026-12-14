package org.ubee.beeflow.engine.spi;

/**
 * Dedicated allowlisted SPI interface for custom Java payload transformations referenced by {@code
 * engine = "JAVA"} mappings ({@code {"bean": "<beanName>"}}).
 */
@FunctionalInterface
public interface ImfTransformer {

  Object transform(Object input);
}
