package org.ubee.beeflow.engine.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Fails fast when the Jasypt master password is blank (mirrors JWT HMAC fail-fast in {@link
 * SecurityConfig}). The encryptor itself remains provided by jasypt-spring-boot.
 */
@Configuration(proxyBeanMethods = false)
public class JasyptConfig {

  /**
   * @throws IllegalStateException if {@code jasypt.encryptor.password} / {@code
   *     JASYPT_ENCRYPTOR_PASSWORD} is blank
   */
  @Bean
  ApplicationRunner jasyptPasswordGuard(
      @Value("${jasypt.encryptor.password:}") String password) {
    if (!StringUtils.hasText(password)) {
      throw new IllegalStateException(
          "Jasypt encryptor not configured: set JASYPT_ENCRYPTOR_PASSWORD "
              + "(jasypt.encryptor.password)");
    }
    return args -> {};
  }
}
