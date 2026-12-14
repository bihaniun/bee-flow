package org.ubee.beeflow.engine.auth;

import java.util.Optional;

/** SPI for Redis (or test) storage of outbound access tokens. */
public interface OutboundTokenStore {

  Optional<OutboundToken> get(String authNodeId);

  void put(String authNodeId, OutboundToken token);

  void evict(String authNodeId);
}
