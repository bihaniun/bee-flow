package org.ubee.beeflow.engine.autoconfigure;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.ubee.beeflow.engine.draftassist.SsrfSafeUrlFetcher;

@ConfigurationProperties(prefix = "beeflow.draft-assist")
public class DraftAssistProperties {

  private boolean enabled = true;
  private Duration fetchTimeout = SsrfSafeUrlFetcher.DEFAULT_TIMEOUT;
  private int fetchMaxBodyBytes = SsrfSafeUrlFetcher.DEFAULT_MAX_BODY_BYTES;
  private final Llm llm = new Llm();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public Duration getFetchTimeout() {
    return fetchTimeout;
  }

  public void setFetchTimeout(Duration fetchTimeout) {
    this.fetchTimeout = fetchTimeout;
  }

  public int getFetchMaxBodyBytes() {
    return fetchMaxBodyBytes;
  }

  public void setFetchMaxBodyBytes(int fetchMaxBodyBytes) {
    this.fetchMaxBodyBytes = fetchMaxBodyBytes;
  }

  public Llm getLlm() {
    return llm;
  }

  public static class Llm {

    private boolean enabled = false;
    private String baseUrl = "http://127.0.0.1:11434";
    private String model = "qwen2.5-coder:7b";
    private Duration timeout = Duration.ofSeconds(60);

    public boolean isEnabled() {
      return enabled;
    }

    public void setEnabled(boolean enabled) {
      this.enabled = enabled;
    }

    public String getBaseUrl() {
      return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
      this.baseUrl = baseUrl;
    }

    public String getModel() {
      return model;
    }

    public void setModel(String model) {
      this.model = model;
    }

    public Duration getTimeout() {
      return timeout;
    }

    public void setTimeout(Duration timeout) {
      this.timeout = timeout;
    }
  }
}
