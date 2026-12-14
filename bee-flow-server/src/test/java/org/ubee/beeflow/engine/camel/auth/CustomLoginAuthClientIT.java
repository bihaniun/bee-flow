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
class CustomLoginAuthClientIT {

  @Autowired private CustomLoginAuthClient customLoginAuthClient;
  @Autowired private CredentialService credentialService;
  @Autowired private ExternalCredentialRepository credentials;

  @BeforeEach
  void clean(WireMockRuntimeInfo wm) {
    credentials.deleteAll();
    wm.getWireMock().resetRequests();
  }

  @Test
  void ensureHitsLoginOnceThenCaches(WireMockRuntimeInfo wm) {
    wm.getWireMock()
        .register(
            post("/login")
                .willReturn(
                    aResponse()
                        .withHeader("Content-Type", "application/json")
                        .withBody(
                            "{\"access_token\":\"sess-1\",\"expires_in\":1800}")));

    credentials.saveAndFlush(
        new ExternalCredential(
            "login-cred",
            credentialService.encrypt("{\"username\":\"u\",\"password\":\"p\"}")));

    OutboundAuthConfig config =
        new OutboundAuthConfig(
            AuthType.CUSTOM_LOGIN,
            "login-cred",
            null,
            null,
            List.of(),
            wm.getHttpBaseUrl() + "/login",
            "POST",
            "$.access_token",
            "$.expires_in",
            null,
            30,
            "Authorization",
            "Bearer ",
            86_400L);

    OutboundToken first = customLoginAuthClient.ensureValidToken("task_auth_login", config);
    OutboundToken second = customLoginAuthClient.ensureValidToken("task_auth_login", config);

    assertThat(first.accessToken()).isEqualTo("sess-1");
    assertThat(second.accessToken()).isEqualTo("sess-1");
    wm.getWireMock().verifyThat(1, postRequestedFor(urlEqualTo("/login")));
  }
}
