package org.ubee.beeflow.engine.camel.transform;

import org.ubee.beeflow.engine.configstore.entities.MappingDefinition;
import org.ubee.beeflow.engine.configstore.repos.MappingDefinitionRepository;
import org.ubee.beeflow.engine.spi.CompiledMapping;
import org.ubee.beeflow.engine.spi.MappingEngine;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Loads {@link MappingDefinition}s, dispatches to registered {@link MappingEngine} SPI beans, and
 * caches compiled mappings keyed by {@code (mappingId, updatedAt)} to avoid per-request spec
 * recompilation.
 */
@Service
public class MappingService {

  private record CachedMapping(Instant updatedAt, String engine, CompiledMapping compiled) {}

  private final MappingDefinitionRepository mappings;
  private final Map<String, MappingEngine> enginesByName;
  private final ConcurrentHashMap<String, CachedMapping> cache = new ConcurrentHashMap<>();

  public MappingService(
      MappingDefinitionRepository mappings, List<MappingEngine> engines) {
    this.mappings = mappings;
    this.enginesByName =
        engines.stream()
            .collect(
                Collectors.toUnmodifiableMap(
                    e -> e.engineName().toUpperCase(Locale.ROOT), e -> e, (a, b) -> b));
  }

  /** Sorted names of all registered {@link MappingEngine} implementations (e.g. JOLT, JAVA). */
  public List<String> registeredEngines() {
    return enginesByName.keySet().stream().sorted().toList();
  }

  /** Validates that {@code engine} is registered and {@code spec} compiles cleanly. */
  public void validate(String engine, String spec) {
    resolveEngine(engine).compile(spec);
  }

  /** Evicts a cached compiled mapping (e.g. after admin update). */
  public void evict(String mappingId) {
    if (mappingId != null) {
      cache.remove(mappingId);
    }
  }

  public Object apply(String mappingId, Object input) {
    if (mappingId == null || mappingId.isBlank()) {
      throw new IllegalArgumentException("mappingId must not be blank");
    }
    MappingDefinition def =
        mappings
            .findByMappingId(mappingId)
            .orElseThrow(() -> new IllegalArgumentException("Unknown mappingId: " + mappingId));

    String engineKey = normalizeEngine(def.getEngine(), mappingId);
    Instant updatedAt = def.getUpdatedAt();
    CachedMapping cached = cache.get(mappingId);
    if (cached != null
        && cached.engine().equals(engineKey)
        && Objects.equals(updatedAt, cached.updatedAt())) {
      return cached.compiled().transform(input);
    }

    MappingEngine engine = resolveEngine(def.getEngine(), mappingId);
    CompiledMapping compiled = engine.compile(def.getSpec());
    cache.put(mappingId, new CachedMapping(updatedAt, engineKey, compiled));
    return compiled.transform(input);
  }

  private MappingEngine resolveEngine(String engineName) {
    return resolveEngine(engineName, null);
  }

  private MappingEngine resolveEngine(String engineName, String mappingId) {
    String key = normalizeEngine(engineName, mappingId);
    MappingEngine engine = enginesByName.get(key);
    if (engine == null) {
      String prefix = mappingId != null ? "Mapping '" + mappingId + "' " : "";
      throw new IllegalArgumentException(
          prefix
              + "unsupported mapping engine '"
              + engineName
              + "'; available: "
              + enginesByName.keySet());
    }
    return engine;
  }

  private static String normalizeEngine(String engineName, String mappingId) {
    if (engineName == null || engineName.isBlank()) {
      String prefix = mappingId != null ? "Mapping '" + mappingId + "' " : "";
      throw new IllegalArgumentException(prefix + "engine must not be blank");
    }
    return engineName.trim().toUpperCase(Locale.ROOT);
  }
}
