package org.ubee.beeflow.engine.camel.transform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.ubee.beeflow.engine.spi.CompiledMapping;
import org.ubee.beeflow.engine.spi.ImfTransformer;
import org.ubee.beeflow.engine.spi.MappingEngine;

/**
 * {@link MappingEngine} dispatching {@code engine = "JAVA"} mappings to allowlisted {@link
 * ImfTransformer} Spring beans specified as {@code {"bean": "<beanName>"}}.
 */
public class JavaBeanMappingEngine implements MappingEngine {

  private final ObjectMapper objectMapper;
  private final Map<String, ImfTransformer> transformers;

  public JavaBeanMappingEngine(
      ObjectMapper objectMapper, Map<String, ImfTransformer> transformers) {
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.transformers = transformers == null ? Map.of() : Map.copyOf(transformers);
  }

  @Override
  public String engineName() {
    return "JAVA";
  }

  /** Sorted names of all allowlisted {@link ImfTransformer} beans. */
  public List<String> registeredBeans() {
    return transformers.keySet().stream().sorted().toList();
  }

  @Override
  public CompiledMapping compile(String spec) {
    if (spec == null || spec.isBlank()) {
      throw new IllegalArgumentException("JAVA mapping spec must not be blank");
    }
    JsonNode node;
    try {
      node = objectMapper.readTree(spec);
    } catch (Exception e) {
      throw new IllegalArgumentException(
          "Invalid JAVA mapping spec (expected {\"bean\":\"...\"}): " + e.getMessage(), e);
    }
    if (!node.isObject() || !node.hasNonNull("bean") || !node.get("bean").isTextual()) {
      throw new IllegalArgumentException("JAVA mapping spec must be JSON object with 'bean' string");
    }
    String beanName = node.get("bean").asText().trim();
    if (beanName.isBlank()) {
      throw new IllegalArgumentException("JAVA mapping spec 'bean' must not be blank");
    }
    ImfTransformer transformer = transformers.get(beanName);
    if (transformer == null) {
      throw new IllegalArgumentException(
          "Unknown Java transformer bean '" + beanName + "'; available: " + registeredBeans());
    }
    return transformer::transform;
  }
}
