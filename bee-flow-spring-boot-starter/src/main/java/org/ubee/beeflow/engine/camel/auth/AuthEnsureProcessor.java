package org.ubee.beeflow.engine.camel.auth;

import java.util.Objects;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundToken;

/**
 * Camel processor for auth operations: ensures a valid outbound token is cached (body = access
 * token). Does not write tokens into IMF.
 */
public class AuthEnsureProcessor implements Processor {

  private final OutboundAuthClientRouter router;
  private final AuthConfigRegistry registry;

  public AuthEnsureProcessor(OutboundAuthClientRouter router, AuthConfigRegistry registry) {
    this.router = Objects.requireNonNull(router);
    this.registry = Objects.requireNonNull(registry);
  }

  @Override
  public void process(Exchange exchange) {
    String authNodeId = exchange.getFromRouteId();
    if (authNodeId == null || authNodeId.isBlank()) {
      Object header = exchange.getIn().getHeader("authNodeId");
      authNodeId = header == null ? null : header.toString();
    }
    if (authNodeId == null || authNodeId.isBlank()) {
      throw new IllegalStateException("AuthEnsureProcessor requires route id or authNodeId header");
    }
    OutboundToken token = router.ensure(authNodeId);
    exchange.getMessage().setBody(token.accessToken());
    registry
        .get(authNodeId)
        .ifPresent(
            (OutboundAuthConfig config) -> {
              String headerName = config.headerName();
              String value = config.valuePrefix() + token.accessToken();
              exchange.getMessage().setHeader(headerName, value);
            });
  }
}
