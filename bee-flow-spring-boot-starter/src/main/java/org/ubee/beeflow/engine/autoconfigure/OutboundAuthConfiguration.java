package org.ubee.beeflow.engine.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import org.ubee.beeflow.engine.auth.OutboundTokenStore;
import org.ubee.beeflow.engine.auth.TokenRefreshGate;
import org.ubee.beeflow.engine.camel.auth.AuthConfigRegistry;
import org.ubee.beeflow.engine.camel.auth.AuthEnsureProcessor;
import org.ubee.beeflow.engine.camel.auth.CustomLoginAuthClient;
import org.ubee.beeflow.engine.camel.auth.OAuth2AuthClient;
import org.ubee.beeflow.engine.camel.auth.OauthPropertiesFunction;
import org.ubee.beeflow.engine.camel.auth.OutboundAuthClientRouter;
import org.ubee.beeflow.engine.camel.auth.RedisOutboundTokenStore;
import org.ubee.beeflow.engine.camel.auth.RedisTokenRefreshGate;
import org.ubee.beeflow.engine.camel.auth.StaticAuthClient;
import org.ubee.beeflow.engine.spi.SecretProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;

/**
 * Outbound auth beans. OAuth2 client registrations are built per auth operation at mint time
 * (not via {@code spring.security.oauth2.client.registration.*}).
 */
@AutoConfiguration
public class OutboundAuthConfiguration {

  /** Satisfies oauth2-client auto-config without requiring static YAML registrations. */
  @Bean
  @ConditionalOnMissingBean(ClientRegistrationRepository.class)
  public ClientRegistrationRepository noopClientRegistrationRepository() {
    return registrationId -> null;
  }

  @Bean
  @ConditionalOnMissingBean(Clock.class)
  public Clock clock() {
    return Clock.systemUTC();
  }

  @Bean
  @ConditionalOnMissingBean(OutboundTokenStore.class)
  public RedisOutboundTokenStore outboundTokenStore(
      StringRedisTemplate redis, ObjectMapper objectMapper, Clock clock) {
    return new RedisOutboundTokenStore(redis, objectMapper, clock);
  }

  @Bean
  @ConditionalOnMissingBean(TokenRefreshGate.class)
  public RedisTokenRefreshGate tokenRefreshGate(StringRedisTemplate redis) {
    return new RedisTokenRefreshGate(redis);
  }

  @Bean
  @ConditionalOnMissingBean
  public AuthConfigRegistry authConfigRegistry() {
    return new AuthConfigRegistry();
  }

  @Bean
  @ConditionalOnMissingBean
  public StaticAuthClient staticAuthClient(
      OutboundTokenStore store,
      TokenRefreshGate gate,
      Clock clock,
      SecretProvider secrets,
      ObjectMapper objectMapper) {
    return new StaticAuthClient(store, gate, clock, secrets, objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean
  public OAuth2AuthClient oauth2AuthClient(
      OutboundTokenStore store,
      TokenRefreshGate gate,
      Clock clock,
      SecretProvider secrets,
      ObjectMapper objectMapper) {
    return new OAuth2AuthClient(store, gate, clock, secrets, objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean
  public CustomLoginAuthClient customLoginAuthClient(
      OutboundTokenStore store,
      TokenRefreshGate gate,
      Clock clock,
      SecretProvider secrets,
      ObjectMapper objectMapper) {
    return new CustomLoginAuthClient(store, gate, clock, secrets, objectMapper);
  }

  @Bean
  @ConditionalOnMissingBean
  public OutboundAuthClientRouter outboundAuthClientRouter(
      AuthConfigRegistry registry,
      StaticAuthClient staticAuthClient,
      OAuth2AuthClient oauth2AuthClient,
      CustomLoginAuthClient customLoginAuthClient) {
    return new OutboundAuthClientRouter(
        registry, staticAuthClient, oauth2AuthClient, customLoginAuthClient);
  }

  @Bean(name = "authEnsureProcessor")
  @ConditionalOnMissingBean(name = "authEnsureProcessor")
  public AuthEnsureProcessor authEnsureProcessor(
      OutboundAuthClientRouter router, AuthConfigRegistry registry) {
    return new AuthEnsureProcessor(router, registry);
  }

  @Bean
  @ConditionalOnMissingBean
  public OauthPropertiesFunction oauthPropertiesFunction(OutboundTokenStore store, Clock clock) {
    return new OauthPropertiesFunction(store, clock);
  }
}
