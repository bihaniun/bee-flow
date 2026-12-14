package org.ubee.beeflow.engine.camel.auth;

import java.time.Clock;
import java.util.Objects;
import org.apache.camel.CamelContext;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spring.boot.CamelContextConfiguration;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;

/**
 * Camel properties function {@code oauth} so YAML can use {@code {{oauth:authNodeId}}} after the
 * auth operation has ensured a cached token.
 */
public class OauthPropertiesFunction implements PropertiesFunction, CamelContextConfiguration {

  private final OutboundTokenStore store;
  private final Clock clock;

  public OauthPropertiesFunction(OutboundTokenStore store, Clock clock) {
    this.store = Objects.requireNonNull(store);
    this.clock = Objects.requireNonNull(clock);
  }

  @Override
  public String getName() {
    return "oauth";
  }

  @Override
  public String apply(String remainder) {
    if (remainder == null || remainder.isBlank()) {
      throw new IllegalArgumentException("oauth placeholder requires authNodeId");
    }
    OutboundToken token =
        store
            .get(remainder)
            .filter(t -> t.isValidAt(clock.instant()))
            .orElseThrow(
                () ->
                    new IllegalStateException(
                        "No valid outbound token for {{oauth:"
                            + remainder
                            + "}}; run auth operation first"));
    return token.accessToken();
  }

  @Override
  public void beforeApplicationStart(CamelContext camelContext) {
    camelContext.getPropertiesComponent().addPropertiesFunction(this);
  }

  @Override
  public void afterApplicationStart(CamelContext camelContext) {}
}
