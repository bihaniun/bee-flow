package org.ubee.beeflow.engine.camel.auth;

import org.ubee.beeflow.engine.configstore.entities.ExternalCredential;
import org.ubee.beeflow.engine.configstore.repos.ExternalCredentialRepository;
import org.ubee.beeflow.engine.spi.SecretProvider;
import org.jasypt.encryption.StringEncryptor;

/**
 * Default {@link SecretProvider}: encrypts secrets for PostgreSQL storage via Jasypt AES-256 and
 * resolves aliases to plaintext at runtime.
 *
 * <p>Storage format: raw {@link StringEncryptor#encrypt(String)} output (no {@code ENC(...)}
 * wrapper). Decrypt with the same encryptor.
 *
 * <p>Registered as the default {@link SecretProvider} bean by {@code BeeFlowEngineAutoConfiguration}.
 */
public class CredentialService implements SecretProvider {

  private final ExternalCredentialRepository credentials;
  private final StringEncryptor encryptor;

  public CredentialService(
      ExternalCredentialRepository credentials, StringEncryptor encryptor) {
    this.credentials = credentials;
    this.encryptor = encryptor;
  }

  @Override
  public String encrypt(String plaintext) {
    if (plaintext == null) {
      throw new IllegalArgumentException("plaintext must not be null");
    }
    return encryptor.encrypt(plaintext);
  }

  @Override
  public String resolve(String alias) {
    if (alias == null || alias.isBlank()) {
      throw new IllegalArgumentException("alias must not be blank");
    }
    ExternalCredential cred =
        credentials
            .findByAlias(alias)
            .orElseThrow(() -> new IllegalArgumentException("Unknown credential alias: " + alias));
    return encryptor.decrypt(cred.getCiphertext());
  }
}
