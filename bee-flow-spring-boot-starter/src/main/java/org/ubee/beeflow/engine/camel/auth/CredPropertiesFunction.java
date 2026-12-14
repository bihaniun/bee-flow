package org.ubee.beeflow.engine.camel.auth;

import org.ubee.beeflow.engine.spi.SecretProvider;
import org.apache.camel.CamelContext;
import org.apache.camel.spi.PropertiesFunction;
import org.apache.camel.spring.boot.CamelContextConfiguration;
import org.springframework.stereotype.Component;

/**
 * Camel properties function {@code cred} so YAML can use {@code {{cred:alias}}} without plaintext.
 * Delegates to the active {@link SecretProvider} SPI bean.
 */
@Component
public class CredPropertiesFunction implements PropertiesFunction, CamelContextConfiguration {

  private final SecretProvider secretProvider;

  public CredPropertiesFunction(SecretProvider secretProvider) {
    this.secretProvider = secretProvider;
  }

  @Override
  public String getName() {
    return "cred";
  }

  @Override
  public String apply(String remainder) {
    return secretProvider.resolve(remainder);
  }

  @Override
  public void beforeApplicationStart(CamelContext camelContext) {
    camelContext.getPropertiesComponent().addPropertiesFunction(this);
  }

  @Override
  public void afterApplicationStart(CamelContext camelContext) {}
}
