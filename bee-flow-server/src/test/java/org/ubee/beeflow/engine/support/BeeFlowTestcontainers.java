package org.ubee.beeflow.engine.support;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Shared Testcontainers infrastructure for Spring tests.
 *
 * <p>Every test that starts a Spring context with a datasource ({@code @SpringBootTest},
 * {@code @DataJpaTest} with {@code replace = NONE}, ...) opts in with
 * {@code @Import(BeeFlowTestcontainers.class)}.
 *
 * <p>Containers are JVM-wide singletons started once in a static initializer and never bound
 * to a Spring context lifecycle, so all cached test contexts share them; Ryuk removes them when
 * the JVM exits. Add further containers as another static field plus registrations
 * in {@link #beeFlowContainerProperties()}.
 */
@TestConfiguration(proxyBeanMethods = false)
public class BeeFlowTestcontainers {

  public static final PostgreSQLContainer<?> POSTGRES =
      new PostgreSQLContainer<>("postgres:16-alpine");

  @SuppressWarnings("resource")
  public static final GenericContainer<?> REDIS =
      new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);

  static {
    POSTGRES.start();
    REDIS.start();
  }

  @Bean
  DynamicPropertyRegistrar beeFlowContainerProperties() {
    return registry -> {
      registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
      registry.add("spring.datasource.username", POSTGRES::getUsername);
      registry.add("spring.datasource.password", POSTGRES::getPassword);
      registry.add("spring.data.redis.host", REDIS::getHost);
      registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379).toString());
    };
  }
}
