package org.ubee.beeflow.engine.camel.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Map;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.camel.route.DbCamelRouteLoader;
import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class AuthEnsureCamelIT {

  private static final String NODE = "task_auth_camel";

  @Autowired private AuthConfigRegistry registry;
  @Autowired private CredentialService credentialService;
  @Autowired private ExternalCredentialRepository credentials;
  @Autowired private DbCamelRouteLoader routeLoader;
  @Autowired private ProducerTemplate producerTemplate;
  @Autowired private CamelContext camelContext;
  @Autowired private OutboundTokenStore store;

  @BeforeEach
  void setUp() {
    credentials.deleteAll();
    store.evict(NODE);
    try {
      routeLoader.unload(NODE);
    } catch (RuntimeException ignored) {
      // not loaded
    }
  }

  @Test
  void ensureProcessorCachesAndOauthPlaceholderResolves() throws Exception {
    credentials.saveAndFlush(
        new ExternalCredential(
            "camel-static", credentialService.encrypt("{\"token\":\"camel-tok\"}")));
    registry.replaceAll(Map.of(NODE, OutboundAuthConfig.staticAuth("camel-static")));

    String yaml =
        """
        - route:
            id: %s
            from: "direct:%s"
            steps:
              - process:
                  ref: authEnsureProcessor
        """
            .formatted(NODE, NODE);
    routeLoader.load(NODE, yaml);

    String body = producerTemplate.requestBody("direct:" + NODE, null, String.class);
    assertThat(body).isEqualTo("camel-tok");

    String resolved = camelContext.resolvePropertyPlaceholders("{{oauth:" + NODE + "}}");
    assertThat(resolved).isEqualTo("camel-tok");
  }

  @Test
  void oauthPlaceholderFailsWhenTokenMissing() {
    store.evict("missing-auth");
    assertThrows(
        Exception.class,
        () -> camelContext.resolvePropertyPlaceholders("{{oauth:missing-auth}}"));
  }
}
