package org.ubee.beeflow.engine.auth;

/** Mode-specific outbound auth client (static / oauth2 / custom login). */
public interface OutboundAuthClient {

  OutboundToken ensureValidToken(String authNodeId, OutboundAuthConfig config);
}
