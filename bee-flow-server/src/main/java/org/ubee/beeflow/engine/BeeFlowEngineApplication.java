package org.ubee.beeflow.engine;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.jpa.JpaRepositoriesAutoConfiguration;

// The starter's BeeFlowEngineAutoConfiguration owns JPA repository scanning for
// org.ubee.beeflow.engine.configstore.repos. Excluding Boot's default scan avoids
// registering the same repository beans twice (overriding is disabled).
@SpringBootApplication(exclude = JpaRepositoriesAutoConfiguration.class)
public class BeeFlowEngineApplication {
  public static void main(String[] args) {
    SpringApplication.run(BeeFlowEngineApplication.class, args);
  }
}
