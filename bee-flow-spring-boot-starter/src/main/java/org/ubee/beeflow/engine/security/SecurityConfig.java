package org.ubee.beeflow.engine.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import jakarta.servlet.DispatcherType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
public class SecurityConfig {

  @Bean
  @ConditionalOnMissingBean
  RateLimitFilter rateLimitFilter(
      ProxyManager<String> rateLimitProxyManager,
      ObjectMapper objectMapper,
      @Value("${beeflow.rate-limit.capacity:20}") long capacity,
      @Value("${beeflow.rate-limit.window-seconds:60}") long windowSeconds) {
    return new RateLimitFilter(rateLimitProxyManager, objectMapper, capacity, windowSeconds);
  }

  @Bean
  @ConditionalOnMissingBean
  IdempotencyFilter idempotencyFilter(
      StringRedisTemplate redis,
      ObjectMapper objectMapper,
      @Value("${beeflow.idempotency.ttl-seconds:86400}") long ttlSeconds,
      @Value("${beeflow.idempotency.in-progress-ttl-seconds:60}") long inProgressTtlSeconds) {
    return new IdempotencyFilter(redis, objectMapper, ttlSeconds, inProgressTtlSeconds);
  }

  @Bean
  @ConditionalOnMissingBean
  JwtAuthenticationConverter jwtAuthenticationConverter() {
    JwtGrantedAuthoritiesConverter scopes = new JwtGrantedAuthoritiesConverter();
    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
    converter.setJwtGrantedAuthoritiesConverter(
        jwt -> {
          Collection<GrantedAuthority> authorities = new ArrayList<>(scopes.convert(jwt));
          Object rolesClaim = jwt.getClaim("roles");
          if (rolesClaim instanceof Collection<?> roles) {
            for (Object roleObj : roles) {
              String role = String.valueOf(roleObj);
              if (!role.startsWith("ROLE_")) {
                role = "ROLE_" + role;
              }
              authorities.add(new SimpleGrantedAuthority(role));
            }
          } else if (rolesClaim instanceof String roles) {
            for (String part : roles.split("[,\\s]+")) {
              if (!StringUtils.hasText(part)) {
                continue;
              }
              String role = part.startsWith("ROLE_") ? part : "ROLE_" + part;
              authorities.add(new SimpleGrantedAuthority(role));
            }
          }
          return authorities;
        });
    return converter;
  }

  @Bean
  @ConditionalOnMissingBean
  CorsConfigurationSource corsConfigurationSource(
      @Value("${beeflow.cors.allowed-origins:http://localhost:5173}") String allowedOrigins) {
    CorsConfiguration config = new CorsConfiguration();
    List<String> origins =
        Arrays.stream(allowedOrigins.split(","))
            .map(String::trim)
            .filter(StringUtils::hasText)
            .toList();
    config.setAllowedOrigins(origins);
    config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
    config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "Idempotency-Key", "X-Caller-Id", "X-Transaction-Id"));
    config.setAllowCredentials(false);
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", config);
    return source;
  }

  @Bean
  @ConditionalOnMissingBean(SecurityFilterChain.class)
  SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      WorkflowRbacAuthorizationManager workflowRbac,
      RateLimitFilter rateLimitFilter,
      IdempotencyFilter idempotencyFilter,
      JwtAuthenticationConverter jwtAuthenticationConverter,
      CorsConfigurationSource corsConfigurationSource)
      throws Exception {
    http.csrf(csrf -> csrf.disable())
        .cors(cors -> cors.configurationSource(corsConfigurationSource))
        .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(
            auth ->
                auth.dispatcherTypeMatchers(DispatcherType.ERROR)
                    .permitAll()
                    .requestMatchers("/actuator/health", "/actuator/health/**")
                    .permitAll()
                    .requestMatchers(
                        HttpMethod.GET,
                        "/",
                        "/index.html",
                        "/favicon.ico",
                        "/assets/**",
                        "/workflows",
                        "/workflows/**",
                        "/integrations",
                        "/integrations/**",
                        "/credentials",
                        "/credentials/**",
                        "/executions",
                        "/executions/**",
                        "/v3/api-docs/**",
                        "/swagger-ui/**",
                        "/swagger-ui.html")
                    .permitAll()
                    .requestMatchers("/api/v1/admin/**")
                    .hasRole("ADMIN")
                    .requestMatchers("/api/v1/workflows/{workflowId}/execute")
                    .access(workflowRbac)
                    .requestMatchers("/api/**")
                    .authenticated()
                    .anyRequest()
                    .denyAll())
        .oauth2ResourceServer(
            oauth2 ->
                oauth2.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
        .addFilterAfter(rateLimitFilter, AuthorizationFilter.class)
        .addFilterAfter(idempotencyFilter, RateLimitFilter.class);
    return http.build();
  }

  /**
   * HMAC decoder when Boot has not already created a JwtDecoder (e.g. via issuer-uri). Fails fast
   * if {@code beeflow.security.jwt.hmac-secret} / {@code BEEFLOW_JWT_HMAC_SECRET} is blank.
   */
  @Bean
  @ConditionalOnMissingBean(JwtDecoder.class)
  JwtDecoder hmacJwtDecoder(@Value("${beeflow.security.jwt.hmac-secret:}") String secret) {
    if (!StringUtils.hasText(secret)) {
      throw new IllegalStateException(
          "JWT decoder not configured: set BEEFLOW_JWT_HMAC_SECRET "
              + "(beeflow.security.jwt.hmac-secret, >=32 bytes for HS256) "
              + "or spring.security.oauth2.resourceserver.jwt.issuer-uri");
    }
    byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
    SecretKey key = new SecretKeySpec(keyBytes, "HmacSHA256");
    return NimbusJwtDecoder.withSecretKey(key).build();
  }
}
