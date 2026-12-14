package org.ubee.beeflow.engine.spi;

/**
 * Service Provider Interface for outbound secret resolution and encryption.
 *
 * <p>Default implementation uses PostgreSQL + Jasypt AES-256 ({@code CredentialService}). Adopters
 * may replace it with HashiCorp Vault, AWS/GCP Secrets Manager, or Kubernetes Secrets by providing
 * a custom {@link SecretProvider} bean.
 */
public interface SecretProvider {

  /** Resolves {@code alias} to plaintext secret material. */
  String resolve(String alias);

  /** Encrypts {@code plaintext} for storage (if supported by the provider). */
  String encrypt(String plaintext);
}
