package org.ubee.beeflow.engine.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import org.junit.jupiter.api.Test;

class AuthTokenEnsuringClientTest {

  private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
  private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  @Test
  void cacheHitDoesNotMint() {
    InMemoryOutboundTokenStore store = new InMemoryOutboundTokenStore();
    store.put("auth-a", new OutboundToken("cached", NOW.plusSeconds(60)));
    CountingMintClient client = new CountingMintClient(store, new JvmTokenRefreshGate(), CLOCK, 0);

    OutboundToken token =
        client.ensureValidToken("auth-a", OutboundAuthConfig.staticAuth("alias"));

    assertThat(token.accessToken()).isEqualTo("cached");
    assertThat(client.mintCount.get()).isZero();
  }

  @Test
  void cacheMissMintsAndStoresEffectiveExpiry() {
    InMemoryOutboundTokenStore store = new InMemoryOutboundTokenStore();
    CountingMintClient client =
        new CountingMintClient(store, new JvmTokenRefreshGate(), CLOCK, 0);
    client.mintToken = new OutboundToken("fresh", NOW.plusSeconds(60));

    OutboundAuthConfig config =
        new OutboundAuthConfig(
            AuthType.STATIC,
            "alias",
            null,
            null,
            List.of(),
            null,
            null,
            null,
            null,
            null,
            30,
            "Authorization",
            "Bearer ",
            86_400L);

    OutboundToken token = client.ensureValidToken("auth-b", config);

    assertThat(token.accessToken()).isEqualTo("fresh");
    assertThat(token.expiresAt()).isEqualTo(NOW.plusSeconds(30)); // 60 - 30 skew
    assertThat(store.get("auth-b")).contains(token);
    assertThat(client.mintCount.get()).isEqualTo(1);
  }

  @Test
  void concurrentEnsureMintsOnce() throws Exception {
    InMemoryOutboundTokenStore store = new InMemoryOutboundTokenStore();
    CountingMintClient client =
        new CountingMintClient(store, new JvmTokenRefreshGate(), CLOCK, 50);
    client.mintToken = new OutboundToken("once", NOW.plusSeconds(120));

    int threads = 16;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<OutboundToken>> futures = new ArrayList<>();
    for (int i = 0; i < threads; i++) {
      futures.add(
          pool.submit(
              () -> {
                start.await();
                return client.ensureValidToken(
                    "auth-c", OutboundAuthConfig.staticAuth("alias"));
              }));
    }
    start.countDown();

    List<String> tokens = new ArrayList<>();
    for (Future<OutboundToken> f : futures) {
      tokens.add(f.get(5, TimeUnit.SECONDS).accessToken());
    }
    pool.shutdown();

    assertThat(client.mintCount.get()).isEqualTo(1);
    assertThat(tokens).containsOnly("once");
  }

  static final class InMemoryOutboundTokenStore implements OutboundTokenStore {
    private final Map<String, OutboundToken> map = new ConcurrentHashMap<>();

    @Override
    public Optional<OutboundToken> get(String authNodeId) {
      return Optional.ofNullable(map.get(authNodeId));
    }

    @Override
    public void put(String authNodeId, OutboundToken token) {
      map.put(authNodeId, token);
    }

    @Override
    public void evict(String authNodeId) {
      map.remove(authNodeId);
    }
  }

  static final class JvmTokenRefreshGate implements TokenRefreshGate {
    private final ConcurrentHashMap<String, ReentrantLock> locks = new ConcurrentHashMap<>();

    @Override
    public <T> T runSingleFlight(String key, Callable<T> action) throws Exception {
      ReentrantLock lock = locks.computeIfAbsent(key, k -> new ReentrantLock());
      lock.lock();
      try {
        return action.call();
      } finally {
        lock.unlock();
      }
    }
  }

  static final class CountingMintClient extends AuthTokenEnsuringClient {
    final AtomicInteger mintCount = new AtomicInteger();
    final long sleepMs;
    volatile OutboundToken mintToken = new OutboundToken("default", NOW.plusSeconds(60));

    CountingMintClient(
        OutboundTokenStore store, TokenRefreshGate gate, Clock clock, long sleepMs) {
      super(store, gate, clock);
      this.sleepMs = sleepMs;
    }

    @Override
    protected OutboundToken mint(String authNodeId, OutboundAuthConfig config) {
      mintCount.incrementAndGet();
      if (sleepMs > 0) {
        try {
          Thread.sleep(sleepMs);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          throw new IllegalStateException(e);
        }
      }
      return mintToken;
    }
  }
}
