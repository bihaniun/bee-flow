package org.ubee.beeflow.engine.camel.auth;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;

/** In-memory map of authNodeId → non-secret auth config, refreshed by HotReload. */
public class AuthConfigRegistry {

  private final ConcurrentHashMap<String, OutboundAuthConfig> configs = new ConcurrentHashMap<>();

  public Optional<OutboundAuthConfig> get(String nodeId) {
    if (nodeId == null || nodeId.isBlank()) {
      return Optional.empty();
    }
    return Optional.ofNullable(configs.get(nodeId));
  }

  public void replaceAll(Map<String, OutboundAuthConfig> next) {
    configs.clear();
    if (next != null) {
      configs.putAll(next);
    }
  }

  public Map<String, OutboundAuthConfig> snapshot() {
    return Map.copyOf(configs);
  }
}
