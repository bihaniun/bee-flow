package org.ubee.beeflow.engine;

import org.ubee.beeflow.engine.support.BeeFlowTestcontainers;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(BeeFlowTestcontainers.class)
class BeeFlowEngineApplicationTest {
  @Test
  void contextLoads() {}
}
