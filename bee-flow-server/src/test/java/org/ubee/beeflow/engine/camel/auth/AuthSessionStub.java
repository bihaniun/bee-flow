package org.ubee.beeflow.engine.camel.auth;

import java.time.Duration;
import java.util.UUID;
import org.apache.camel.builder.RouteBuilder;
/**
 * Legacy demo route retained for SessionTokenServiceTest only — not a Spring {@code @Component}.
 * Prefer {@link AuthEnsureProcessor} for outbound auth operations.
 */
public class AuthSessionStub extends RouteBuilder {

  static final String DEMO_KEY = "session:demo";
  private static final Duration DEMO_TTL = Duration.ofMinutes(30);

  private final SessionTokenService sessions;

  public AuthSessionStub(SessionTokenService sessions) {
    this.sessions = sessions;
  }

  @Override
  public void configure() {
    from("direct:auth_demo")
        .process(
            exchange -> {
              String token =
                  sessions
                      .get(DEMO_KEY)
                      .orElseGet(
                          () -> {
                            String fresh = "fake-token-" + UUID.randomUUID();
                            sessions.put(DEMO_KEY, fresh, DEMO_TTL);
                            return fresh;
                          });
              exchange.getMessage().setBody(token);
            });
  }
}
