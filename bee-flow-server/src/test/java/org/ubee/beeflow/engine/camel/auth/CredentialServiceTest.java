package org.ubee.beeflow.engine.camel.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import org.apache.camel.CamelContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class CredentialServiceTest {

  @Autowired private CredentialService credentialService;
  @Autowired private ExternalCredentialRepository credentials;
  @Autowired private CamelContext camelContext;
  @Autowired private JdbcTemplate jdbc;

  @BeforeEach
  void cleanCredentials() {
    credentials.deleteAll();
  }

  @Test
  void encryptStoreResolveRoundTripWithoutPlaintextInDb() {
    String plaintext = "super-secret-api-key";

    String ciphertext = credentialService.encrypt(plaintext);
    credentials.saveAndFlush(new ExternalCredential("bureau-prod", ciphertext));

    String stored =
        jdbc.queryForObject(
            "SELECT ciphertext FROM external_credential WHERE alias = ?",
            String.class,
            "bureau-prod");
    assertThat(stored).isNotBlank().doesNotContain(plaintext);

    assertThat(credentialService.resolve("bureau-prod")).isEqualTo(plaintext);
  }

  @Test
  void resolveUnknownAliasThrows() {
    assertThrows(
        IllegalArgumentException.class, () -> credentialService.resolve("missing-alias"));
  }

  @Test
  void camelCredPlaceholderResolvesSeededCredential() throws Exception {
    String plaintext = "bureau-token-xyz";
    credentials.saveAndFlush(
        new ExternalCredential("bureau-prod", credentialService.encrypt(plaintext)));

    String resolved = camelContext.resolvePropertyPlaceholders("{{cred:bureau-prod}}");

    assertThat(resolved).isEqualTo(plaintext);
  }
}
