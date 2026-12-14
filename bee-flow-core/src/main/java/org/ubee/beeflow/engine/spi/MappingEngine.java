package org.ubee.beeflow.engine.spi;

/**
 * Service Provider Interface for declarative To/From payload transformation engines (e.g. JOLT,
 * JSONata, FreeMarker).
 *
 * <p>Custom implementations registered as Spring beans are automatically discovered by {@code
 * MappingService} via {@link #engineName()}.
 */
public interface MappingEngine {

  /** Case-insensitive engine identifier stored in {@code mapping_definition.engine}, e.g. {@code "JOLT"}. */
  String engineName();

  /**
   * Parses and compiles {@code spec} into a thread-safe {@link CompiledMapping}.
   *
   * @throws IllegalArgumentException if {@code spec} is blank or invalid
   */
  CompiledMapping compile(String spec);

  /** Convenience method for one-shot compilation and transformation. */
  default Object transform(String spec, Object input) {
    return compile(spec).transform(input);
  }
}
