package org.ubee.beeflow.engine.configstore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.stereotype.Component;

/**
 * Publishes and subscribes to Redis pub/sub reload events so multi-replica deployments pick up
 * admin config changes immediately instead of waiting for the next poll interval.
 */
@Component
public class ConfigReloadNotifier {

  public static final String CHANNEL = "beeflow:config:reload";
  private static final Logger log = LoggerFactory.getLogger(ConfigReloadNotifier.class);

  private final StringRedisTemplate redis;

  public ConfigReloadNotifier(StringRedisTemplate redis) {
    this.redis = redis;
  }

  /** Broadcasts a reload hint to all replicas; failures are logged and never break admin writes. */
  public void notifyReload(String reason) {
    try {
      redis.convertAndSend(CHANNEL, reason == null ? "refresh" : reason);
    } catch (RuntimeException e) {
      log.warn("Failed to publish Redis config reload event: {}", e.getMessage());
    }
  }

  @Configuration(proxyBeanMethods = false)
  @ConditionalOnProperty(
      name = "beeflow.reload-pubsub.enabled",
      havingValue = "true",
      matchIfMissing = true)
  static class PubSubConfig {
    @Bean
    RedisMessageListenerContainer beeflowReloadListenerContainer(
        RedisConnectionFactory connectionFactory, HotReloadService hotReloadService) {
      RedisMessageListenerContainer container = new RedisMessageListenerContainer();
      container.setConnectionFactory(connectionFactory);
      container.addMessageListener(
          (message, pattern) -> hotReloadService.refresh(), new ChannelTopic(CHANNEL));
      return container;
    }
  }
}
