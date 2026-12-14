package org.ubee.beeflow.engine.api;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Supports single-JAR bundled Admin UI delivery ({@code mvn package -Pbundle-ui}) by forwarding
 * React Router client-side paths to {@code /index.html}.
 */
@Configuration(proxyBeanMethods = false)
public class SpaWebConfig implements WebMvcConfigurer {

  @Override
  public void addViewControllers(ViewControllerRegistry registry) {
    registry.addViewController("/workflows").setViewName("forward:/index.html");
    registry.addViewController("/workflows/{workflowId}/{version}").setViewName("forward:/index.html");
    registry.addViewController("/integrations").setViewName("forward:/index.html");
    registry.addViewController("/integrations/{nodeId}").setViewName("forward:/index.html");
    registry.addViewController("/credentials").setViewName("forward:/index.html");
    registry.addViewController("/executions").setViewName("forward:/index.html");
    registry.addViewController("/executions/{id}").setViewName("forward:/index.html");
  }
}
