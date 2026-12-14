package org.ubee.beeflow.engine.observability;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LogMaskingConverterTest {

  @Test
  void redactsBearerTokenAndPasswordJsonField() {
    String input =
        "Authorization Bearer abc.def and body {\"password\":\"secret\",\"ok\":true}";

    String masked = LogMaskingConverter.mask(input);

    assertThat(masked).doesNotContain("abc.def");
    assertThat(masked).doesNotContain("secret");
    assertThat(masked).contains("***");
    assertThat(masked).contains("\"ok\":true");
  }

  @Test
  void redactsClientSecretAuthorizationAndEncCiphertext() {
    String input =
        "{\"client_secret\":\"s3cret\",\"authorization\":\"Basic xyz\"} ENC(AbCdEf123) password=hunter2";

    String masked = LogMaskingConverter.mask(input);

    assertThat(masked).doesNotContain("s3cret");
    assertThat(masked).doesNotContain("Basic xyz");
    assertThat(masked).doesNotContain("AbCdEf123");
    assertThat(masked).doesNotContain("hunter2");
    assertThat(masked).contains("***");
  }

  @Test
  void redactsPlaintextJsonField() {
    String input = "{\"plaintext\":\"sekrit\",\"alias\":\"db-pass\"}";

    String masked = LogMaskingConverter.mask(input);

    assertThat(masked).doesNotContain("sekrit");
    assertThat(masked).contains("\"plaintext\":\"***\"");
    assertThat(masked).contains("\"alias\":\"db-pass\"");
  }
}
