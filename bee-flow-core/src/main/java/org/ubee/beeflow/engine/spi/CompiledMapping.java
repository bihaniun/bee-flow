package org.ubee.beeflow.engine.spi;

/**
 * A pre-compiled declarative payload transform produced by a {@link MappingEngine}.
 * Implementations must be thread-safe for concurrent execution across workflow threads.
 */
@FunctionalInterface
public interface CompiledMapping {

  /** Applies the compiled transformation to {@code input} and returns the transformed payload. */
  Object transform(Object input);
}
