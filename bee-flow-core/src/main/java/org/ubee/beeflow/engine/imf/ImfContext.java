package org.ubee.beeflow.engine.imf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe workflow context carried across serial and parallel (LiteFlow WHEN) steps.
 *
 * <p>{@code requestData} is an immutable, null-tolerant snapshot taken at creation time. {@code
 * enrichedData} is a {@link ConcurrentHashMap} whose nested maps and lists are deep-frozen; {@link
 * #mergeEnriched} is synchronized so multi-key patches apply atomically.
 */
public final class ImfContext {

  private final ImfHeader header;
  private final Map<String, Object> requestData;
  private final ConcurrentHashMap<String, Object> enrichedData;
  private final CopyOnWriteArrayList<AuditEntry> auditTrail;

  private ImfContext(ImfHeader header, Map<String, Object> requestData) {
    this.header = Objects.requireNonNull(header, "header must not be null");
    this.requestData = copyRequestData(requestData);
    this.enrichedData = new ConcurrentHashMap<>();
    this.auditTrail = new CopyOnWriteArrayList<>();
  }

  public static ImfContext create(ImfHeader header, Map<String, Object> requestData) {
    return new ImfContext(header, requestData);
  }

  public ImfHeader getHeader() {
    return header;
  }

  public Map<String, Object> getRequestData() {
    return requestData;
  }

  /** Deep-copies into unmodifiable views while preserving null values (unlike {@link Map#copyOf}). */
  private static Map<String, Object> copyRequestData(Map<String, Object> source) {
    Objects.requireNonNull(source, "requestData must not be null");
    Map<String, Object> copy = new LinkedHashMap<>();
    for (Map.Entry<String, Object> e : source.entrySet()) {
      copy.put(e.getKey(), copyRequestValue(e.getValue()));
    }
    return Collections.unmodifiableMap(copy);
  }

  private static Object copyRequestValue(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Map<?, ?> m) {
      Map<String, Object> nested = new LinkedHashMap<>();
      for (Map.Entry<?, ?> e : m.entrySet()) {
        nested.put((String) e.getKey(), copyRequestValue(e.getValue()));
      }
      return Collections.unmodifiableMap(nested);
    }
    if (value instanceof List<?> l) {
      List<Object> nested = new ArrayList<>(l.size());
      for (Object elem : l) {
        nested.add(copyRequestValue(elem));
      }
      return Collections.unmodifiableList(nested);
    }
    return value;
  }

  public Map<String, Object> getEnrichedData() {
    return Collections.unmodifiableMap(enrichedData);
  }

  public List<AuditEntry> getAuditTrail() {
    return Collections.unmodifiableList(auditTrail);
  }

  /**
   * Returns a canonical unmodifiable {@code Map} view ({@code header}, {@code requestData}, {@code
   * enrichedData}) suitable for declarative transform engines such as JOLT.
   */
  public Map<String, Object> toMap() {
    Map<String, Object> headerMap = new LinkedHashMap<>();
    headerMap.put("transactionId", header.transactionId());
    headerMap.put("workflowId", header.workflowId());
    headerMap.put("workflowVersion", header.workflowVersion());
    headerMap.put("timestamp", header.timestamp() == null ? null : header.timestamp().toString());
    headerMap.put("callerId", header.callerId());

    Map<String, Object> envelope = new LinkedHashMap<>();
    envelope.put("header", Collections.unmodifiableMap(headerMap));
    envelope.put("requestData", requestData);
    envelope.put("enrichedData", Collections.unmodifiableMap(new LinkedHashMap<>(enrichedData)));
    return Collections.unmodifiableMap(envelope);
  }

  /**
   * Atomically validates and deep-merges {@code patch} into {@code enrichedData}. Nested maps merge
   * recursively; lists replace wholesale. Null values or non-String keys at any nesting level cause
   * the entire patch to be rejected with {@link IllegalArgumentException}.
   */
  public synchronized void mergeEnriched(Map<String, Object> patch) {
    Objects.requireNonNull(patch, "patch must not be null");
    validateMap(patch, "");
    for (Map.Entry<String, Object> entry : patch.entrySet()) {
      enrichedData.merge(entry.getKey(), freeze(entry.getValue()), ImfContext::deepMerge);
    }
  }

  public void appendAudit(AuditEntry entry) {
    auditTrail.add(entry);
  }

  private static void validateMap(Map<?, ?> map, String prefix) {
    for (Map.Entry<?, ?> e : map.entrySet()) {
      if (e.getKey() == null) {
        throw new IllegalArgumentException("mergeEnriched: null key at path '" + prefix + "'");
      }
      if (!(e.getKey() instanceof String)) {
        throw new IllegalArgumentException(
            "mergeEnriched: non-String key '" + e.getKey() + "' at path '" + prefix + "'");
      }
      String path = prefix.isEmpty() ? (String) e.getKey() : prefix + "." + e.getKey();
      if (e.getValue() == null) {
        throw new IllegalArgumentException(
            "mergeEnriched: null value not permitted for key '" + path + "'");
      }
      if (e.getValue() instanceof Map) {
        validateMap((Map<?, ?>) e.getValue(), path);
      } else if (e.getValue() instanceof List) {
        validateList((List<?>) e.getValue(), path);
      }
    }
  }

  private static void validateList(List<?> list, String prefix) {
    for (int i = 0; i < list.size(); i++) {
      Object elem = list.get(i);
      String path = prefix + "[" + i + "]";
      if (elem == null) {
        throw new IllegalArgumentException(
            "mergeEnriched: null element not permitted at '" + path + "'");
      }
      if (elem instanceof Map) {
        validateMap((Map<?, ?>) elem, path);
      } else if (elem instanceof List) {
        validateList((List<?>) elem, path);
      }
    }
  }

  private static Object freeze(Object value) {
    if (value instanceof Map<?, ?> m) {
      Map<String, Object> copy = new HashMap<>();
      for (Map.Entry<?, ?> e : m.entrySet()) {
        copy.put((String) e.getKey(), freeze(e.getValue()));
      }
      return Map.copyOf(copy);
    }
    if (value instanceof List<?> l) {
      List<Object> copy = new ArrayList<>(l.size());
      for (Object elem : l) {
        copy.add(freeze(elem));
      }
      return List.copyOf(copy);
    }
    return value;
  }

  @SuppressWarnings("unchecked")
  private static Object deepMerge(Object existing, Object incoming) {
    if (existing instanceof Map<?, ?> && incoming instanceof Map<?, ?>) {
      Map<String, Object> existingMap = (Map<String, Object>) existing;
      Map<String, Object> incomingMap = (Map<String, Object>) incoming;
      Map<String, Object> temp = new HashMap<>(existingMap);
      for (Map.Entry<String, Object> e : incomingMap.entrySet()) {
        temp.merge(e.getKey(), e.getValue(), ImfContext::deepMerge);
      }
      return Map.copyOf(temp);
    }
    return incoming;
  }
}
