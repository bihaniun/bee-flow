package org.ubee.beeflow.engine.camel.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class StaticAuthClientIT {

  @Autowired private StaticAuthClient staticAuthClient;
  @Autowired private CredentialService credentialService;
  @Autowired private ExternalCredentialRepository credentials;
  @Autowired private OutboundTokenStore store;

  @BeforeEach
  void clean() {
    credentials.deleteAll();
  }

  @Test
  void ensureCachesJsonTokenAndHitsCacheOnSecondCall() {
    credentials.saveAndFlush(
        new ExternalCredential(
            "static-json",
            credentialService.encrypt("{\"token\":\"static-abc\"}")));

    OutboundAuthConfig config = OutboundAuthConfig.staticAuth("static-json");
    OutboundToken first = staticAuthClient.ensureValidToken("task_auth_static", config);
    OutboundToken second = staticAuthClient.ensureValidToken("task_auth_static", config);

    assertThat(first.accessToken()).isEqualTo("static-abc");
    assertThat(second.accessToken()).isEqualTo("static-abc");
    assertThat(store.get("task_auth_static")).isPresent();
  }

  @Test
  void ensureAcceptsLegacyRawVaultSecret() {
    credentials.saveAndFlush(
        new ExternalCredential("static-raw", credentialService.encrypt("raw-token")));

    OutboundToken token =
        staticAuthClient.ensureValidToken(
            "task_auth_raw", OutboundAuthConfig.staticAuth("static-raw"));

    assertThat(token.accessToken()).isEqualTo("raw-token");
  }
}
