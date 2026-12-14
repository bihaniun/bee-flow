package org.ubee.beeflow.engine.imf;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Objects;

/**
 * Type-safe helper for projecting slices of {@link ImfContext} into Java records or DTOs without
 * unchecked nested {@code Map} casts or domain-specific {@code ImfContext} subclasses.
 */
public class ImfSliceReader {

  private final ObjectMapper tolerantMapper;

  public ImfSliceReader(ObjectMapper objectMapper) {
    Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.tolerantMapper =
        objectMapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
  }

  public <T> T readRequest(ImfContext ctx, Class<T> sliceType) {
    Objects.requireNonNull(ctx, "ctx must not be null");
    Objects.requireNonNull(sliceType, "sliceType must not be null");
    return tolerantMapper.convertValue(ctx.getRequestData(), sliceType);
  }

  /**
   * Resolves a dot-separated path within {@link ImfContext#getEnrichedData()} (accepting an
   * optional {@code enrichedData.} prefix) and converts the subtree into {@code sliceType}, or
   * returns {@code null} if any segment along the path is missing or non-map.
   */
  public <T> T readEnriched(ImfContext ctx, String dotPath, Class<T> sliceType) {
    Objects.requireNonNull(ctx, "ctx must not be null");
    Objects.requireNonNull(sliceType, "sliceType must not be null");
    if (dotPath == null || dotPath.isBlank()) {
      return tolerantMapper.convertValue(ctx.getEnrichedData(), sliceType);
    }
    String normalized = dotPath.trim();
    if (normalized.startsWith("enrichedData.")) {
      normalized = normalized.substring("enrichedData.".length());
    }
    Object current = ctx.getEnrichedData();
    for (String segment : normalized.split("\\.")) {
      if (!(current instanceof Map<?, ?> map)) {
        return null;
      }
      current = map.get(segment);
      if (current == null) {
        return null;
      }
    }
    return tolerantMapper.convertValue(current, sliceType);
  }
}
