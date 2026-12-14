package org.ubee.beeflow.engine.orchestration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class VersionComparatorTest {

  @Test
  void comparesNumericVersionsNumerically() {
    assertThat(VersionComparator.INSTANCE.compare("10", "2")).isGreaterThan(0);
    assertThat(VersionComparator.INSTANCE.compare("1.10.0", "1.2.9")).isGreaterThan(0);
    assertThat(VersionComparator.INSTANCE.compare("2.0", "2.0.0")).isLessThanOrEqualTo(0);
    assertThat(VersionComparator.INSTANCE.compare("1", "1")).isZero();
  }
}
