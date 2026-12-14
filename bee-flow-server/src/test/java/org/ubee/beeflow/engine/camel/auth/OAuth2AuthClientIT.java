package org.ubee.beeflow.engine.camel.auth;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.ubee.beeflow.engine.auth.AuthType;
import org.ubee.beeflow.engine.auth.OutboundAuthConfig;
import org.ubee.beeflow.engine.auth.OutboundToken;
import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
@WireMockTest
class OAuth2AuthClientIT {

  @Autowired private OAuth2AuthClient oauth2AuthClient;
  @Autowired private CredentialService credentialService;
  @Autowired private ExternalCredentialRepository credentials;

  @BeforeEach
  void clean(WireMockRuntimeInfo wm) {
    credentials.deleteAll();
    wm.getWireMock().resetRequests();
  }

  @Test
  void ensureHitsTokenEndpointOnceThenCaches(WireMockRuntimeInfo wm) {
    wm.getWireMock()
        .register(
            post("/oauth/token")
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            "{\"access_token\":\"atk-1\",\"token_type\":\"Bearer\",\"expires_in\":3600}")));

    credentials.saveAndFlush(
        new ExternalCredential(
            "oauth-cred",
            credentialService.encrypt(
                "{\"clientId\":\"cid\",\"clientSecret\":\"csecret\"}")));

    OutboundAuthConfig config =
        new OutboundAuthConfig(
            AuthType.OAUTH2,
            "oauth-cred",
            wm.getHttpBaseUrl() + "/oauth/token",
            "client_credentials",
            List.of("read"),
            null,
            null,
            null,
            null,
            null,
            30,
            "Authorization",
            "Bearer ",
            86_400L);

    OutboundToken first = oauth2AuthClient.ensureValidToken("task_auth_oauth", config);
    OutboundToken second = oauth2AuthClient.ensureValidToken("task_auth_oauth", config);

    assertThat(first.accessToken()).isEqualTo("atk-1");
    assertThat(second.accessToken()).isEqualTo("atk-1");
    wm.getWireMock().verifyThat(1, postRequestedFor(urlEqualTo("/oauth/token")));
  }
}
