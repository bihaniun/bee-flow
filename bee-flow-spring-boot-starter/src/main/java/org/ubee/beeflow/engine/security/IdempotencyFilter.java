package org.ubee.beeflow.engine.security;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Caches successful workflow execute responses when {@code Idempotency-Key} is present.
 *
 * <ul>
 *   <li>Concurrent in-flight duplicates receive {@code 409 Conflict}.
 *   <li>Reusing the same {@code Idempotency-Key} with a different request payload receives {@code
 *       422 Unprocessable Entity}.
 * </ul>
 */
public class IdempotencyFilter extends OncePerRequestFilter {

  private static final Pattern EXECUTE_PATH =
      Pattern.compile("^/api/v1/workflows/([^/]+)/execute$");
  private static final String HEADER = "Idempotency-Key";
  private static final String IN_PROGRESS_PREFIX = "IN_PROGRESS:";

  private final StringRedisTemplate redis;
  private final ObjectMapper objectMapper;
  private final Duration ttl;
  private final Duration inProgressTtl;

  public IdempotencyFilter(
      StringRedisTemplate redis,
      ObjectMapper objectMapper,
      @Value("${beeflow.idempotency.ttl-seconds:86400}") long ttlSeconds,
      @Value("${beeflow.idempotency.in-progress-ttl-seconds:60}") long inProgressTtlSeconds) {
    this.redis = redis;
    this.objectMapper = objectMapper;
    this.ttl = Duration.ofSeconds(ttlSeconds);
    this.inProgressTtl = Duration.ofSeconds(inProgressTtlSeconds);
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    if (!"POST".equalsIgnoreCase(request.getMethod())) {
      return true;
    }
    if (!EXECUTE_PATH.matcher(request.getRequestURI()).matches()) {
      return true;
    }
    String key = request.getHeader(HEADER);
    return key == null || key.isBlank();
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
    String idemKey = request.getHeader(HEADER).trim();
    String clientId = resolveClientId();
    String redisKey = "idem:" + clientId + ":" + workflowId + ":" + idemKey;

    byte[] requestBytes = request.getInputStream().readAllBytes();
    String requestHash = sha256Hex(requestBytes);
    HttpServletRequest replayableRequest = new CachedBodyHttpServletRequest(request, requestBytes);

    Boolean claimed =
        redis.opsForValue().setIfAbsent(redisKey, IN_PROGRESS_PREFIX + requestHash, inProgressTtl);
    if (Boolean.FALSE.equals(claimed)) {
      String existing = redis.opsForValue().get(redisKey);
      if (existing == null) {
        writeConflict(response);
        return;
      }
      if (existing.startsWith(IN_PROGRESS_PREFIX)) {
        if (!existing.substring(IN_PROGRESS_PREFIX.length()).equals(requestHash)) {
          writePayloadMismatch(response);
          return;
        }
        writeConflict(response);
        return;
      }
      CachedResponse cached = objectMapper.readValue(existing, CachedResponse.class);
      if (cached.requestHash() != null && !cached.requestHash().equals(requestHash)) {
        writePayloadMismatch(response);
        return;
      }
      writeCached(response, cached);
      return;
    }

    ContentCachingResponseWrapper wrapped = new ContentCachingResponseWrapper(response);
    try {
      filterChain.doFilter(replayableRequest, wrapped);
      int status = wrapped.getStatus();
      if (status >= 200 && status < 300) {
        byte[] body = wrapped.getContentAsByteArray();
        CachedResponse cached =
            new CachedResponse(
                status,
                wrapped.getContentType(),
                new String(body, StandardCharsets.UTF_8),
                requestHash);
        redis
            .opsForValue()
            .set(
                redisKey,
                objectMapper.writeValueAsString(cached),
                ttl.toSeconds(),
                TimeUnit.SECONDS);
      } else {
        redis.delete(redisKey);
      }
      wrapped.copyBodyToResponse();
    } catch (Exception e) {
      redis.delete(redisKey);
      throw e;
    }
  }

  private void writeConflict(HttpServletResponse response) throws IOException {
    response.setStatus(HttpServletResponse.SC_CONFLICT);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    objectMapper.writeValue(
        response.getOutputStream(), Map.of("message", "Idempotent request in progress"));
  }

  private void writePayloadMismatch(HttpServletResponse response) throws IOException {
    response.setStatus(422);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    objectMapper.writeValue(
        response.getOutputStream(),
        Map.of("message", "Idempotency-Key reused with a different request payload"));
  }

  private void writeCached(HttpServletResponse response, CachedResponse cached) throws IOException {
    response.setStatus(cached.status());
    if (cached.contentType() != null) {
      response.setContentType(cached.contentType());
    } else {
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    }
    byte[] bytes =
        cached.body() == null ? new byte[0] : cached.body().getBytes(StandardCharsets.UTF_8);
    response.setContentLength(bytes.length);
    response.getOutputStream().write(bytes);
  }

  private static String resolveClientId() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null
        || !auth.isAuthenticated()
        || auth.getName() == null
        || auth.getName().isBlank()) {
      return "anonymous";
    }
    return auth.getName();
  }

  private static String sha256Hex(byte[] data) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(data));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 unavailable", e);
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record CachedResponse(int status, String contentType, String body, String requestHash) {}

  private static final class CachedBodyHttpServletRequest extends HttpServletRequestWrapper {
    private final byte[] body;

    CachedBodyHttpServletRequest(HttpServletRequest request, byte[] body) {
      super(request);
      this.body = body;
    }

    @Override
    public ServletInputStream getInputStream() {
      ByteArrayInputStream bais = new ByteArrayInputStream(body);
      return new ServletInputStream() {
        @Override
        public boolean isFinished() {
          return bais.available() == 0;
        }

        @Override
        public boolean isReady() {
          return true;
        }

        @Override
        public void setReadListener(ReadListener readListener) {}

        @Override
        public int read() {
          return bais.read();
        }
      };
    }

    @Override
    public BufferedReader getReader() {
      return new BufferedReader(new InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
    }
  }
}
