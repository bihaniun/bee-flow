package org.ubee.beeflow.engine.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.bucket4j.Bandwidth;
import io.github.bucket4j.BucketConfiguration;
import io.github.bucket4j.distributed.BucketProxy;
import io.github.bucket4j.distributed.proxy.ProxyManager;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rate-limits {@code POST /api/v1/workflows/{id}/execute} per client subject + workflow using
 * Bucket4j backed by Redis (Lettuce).
 */
public class RateLimitFilter extends OncePerRequestFilter {

  private static final Pattern EXECUTE_PATH =
      Pattern.compile("^/api/v1/workflows/([^/]+)/execute$");

  private final ProxyManager<String> proxyManager;
  private final ObjectMapper objectMapper;
  private final long capacity;
  private final Duration window;

  public RateLimitFilter(
      ProxyManager<String> proxyManager,
      ObjectMapper objectMapper,
      @Value("${beeflow.rate-limit.capacity:20}") long capacity,
      @Value("${beeflow.rate-limit.window-seconds:60}") long windowSeconds) {
    this.proxyManager = proxyManager;
    this.objectMapper = objectMapper;
    this.capacity = capacity;
    this.window = Duration.ofSeconds(windowSeconds);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (!"POST".equalsIgnoreCase(request.getMethod())) {
      return true;
    }
    return !EXECUTE_PATH.matcher(request.getRequestURI()).matches();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    Matcher matcher = EXECUTE_PATH.matcher(request.getRequestURI());
    if (!matcher.matches()) {
      filterChain.doFilter(request, response);
      return;
    }
    String workflowId = matcher.group(1);
    String clientId = resolveClientId();
    String bucketKey = "rate:" + clientId + ":" + workflowId;

    Supplier<BucketConfiguration> configSupplier =
        () ->
            BucketConfiguration.builder()
                .addLimit(Bandwidth.simple(capacity, window))
                .build();
    BucketProxy bucket = proxyManager.getProxy(bucketKey, configSupplier);

    if (!bucket.tryConsume(1)) {
      response.setStatus(429);
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      objectMapper.writeValue(response.getOutputStream(), Map.of("message", "Rate limit exceeded"));
      return;
    }

    filterChain.doFilter(request, response);
  }

  private static String resolveClientId() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || !auth.isAuthenticated() || auth.getName() == null || auth.getName().isBlank()) {
      return "anonymous";
    }
    return auth.getName();
  }
}
