package org.ubee.beeflow.engine.draftassist;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.ubee.beeflow.engine.draftassist.SsrfSafeUrlFetcher.HttpExchange;

class SsrfSafeUrlFetcherTest {

  private static final Duration TIMEOUT = Duration.ofSeconds(10);
  private static final int MAX_BODY_BYTES = 2 * 1024 * 1024;
  private static final String OPENAPI_BODY = "{\"openapi\":\"3.0.3\"}";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "http://127.0.0.1/openapi.json",
        "http://169.254.169.254/latest/meta-data",
        "http://[::1]/openapi.json",
        "http://10.0.0.8/openapi.json",
        "http://172.16.1.1/openapi.json",
        "http://192.168.1.20/openapi.json",
        "http://169.254.1.1/openapi.json",
        "http://0.0.0.0/openapi.json"
      })
  void rejectsBlockedLiteralAddressesWithoutHttp(String url) {
    AtomicBoolean httpCalled = new AtomicBoolean();
    SsrfSafeUrlFetcher fetcher =
        fetcher(host -> InetAddress.getAllByName(host), recordingHttp(httpCalled, OPENAPI_BODY));

    assertThatThrownBy(() -> fetcher.fetch(url))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class);
    assertThat(httpCalled).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "file:/tmp/openapi.json",
        "file:///tmp/openapi.json",
        "ftp://example.com/openapi.json",
        "gopher://example.com/openapi.json"
      })
  void rejectsNonHttpSchemesWithoutResolvingOrFetching(String url) {
    AtomicBoolean resolved = new AtomicBoolean();
    AtomicBoolean httpCalled = new AtomicBoolean();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> {
              resolved.set(true);
              return InetAddress.getAllByName(host);
            },
            recordingHttp(httpCalled, OPENAPI_BODY));

    assertThatThrownBy(() -> fetcher.fetch(url))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class);
    assertThat(resolved).isFalse();
    assertThat(httpCalled).isFalse();
  }

  @ParameterizedTest
  @ValueSource(ints = {0x0A000001, 0xAC100001, 0xC0A80001, 0x7F000001, 0xA9FEA9FE})
  void rejectsHostnameThatResolvesToBlockedAddress(int packedIpv4) throws Exception {
    AtomicBoolean httpCalled = new AtomicBoolean();
    byte[] address =
        new byte[] {
          (byte) (packedIpv4 >>> 24),
          (byte) (packedIpv4 >>> 16),
          (byte) (packedIpv4 >>> 8),
          (byte) packedIpv4
        };
    InetAddress blocked = InetAddress.getByAddress(address);
    SsrfSafeUrlFetcher fetcher =
        fetcher(host -> new InetAddress[] {blocked}, recordingHttp(httpCalled, OPENAPI_BODY));

    assertThatThrownBy(() -> fetcher.fetch("https://docs.example/openapi.json"))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class);
    assertThat(httpCalled).isFalse();
  }

  @Test
  void allowsHttpsHostThatResolvesToPublicIpAndReturnsBody() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {1, 1, 1, 1});
    AtomicReference<URI> requested = new AtomicReference<>();
    AtomicReference<InetAddress> pinned = new AtomicReference<>();
    AtomicReference<Duration> seenTimeout = new AtomicReference<>();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> {
              assertThat(host).isEqualTo("docs.example");
              return new InetAddress[] {publicIp};
            },
            (uri, pinnedAddress, timeout, maxBodyBytes) -> {
              requested.set(uri);
              pinned.set(pinnedAddress);
              seenTimeout.set(timeout);
              assertThat(maxBodyBytes).isEqualTo(MAX_BODY_BYTES);
              return HttpExchange.ok(OPENAPI_BODY.getBytes(StandardCharsets.UTF_8));
            });

    String body = fetcher.fetch("https://docs.example/openapi.json");

    assertThat(body).isEqualTo(OPENAPI_BODY);
    assertThat(requested.get()).isEqualTo(URI.create("https://docs.example/openapi.json"));
    assertThat(pinned.get()).isEqualTo(publicIp);
    assertThat(seenTimeout.get()).isEqualTo(TIMEOUT);
  }

  @Test
  void pinsHttpConnectToValidatedAddressWhenDnsWouldRebind() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {1, 1, 1, 1});
    InetAddress rebound =
        InetAddress.getByAddress(new byte[] {(byte) 169, (byte) 254, (byte) 169, (byte) 254});
    AtomicInteger resolves = new AtomicInteger();
    AtomicReference<InetAddress> pinned = new AtomicReference<>();
    AtomicReference<URI> requested = new AtomicReference<>();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> {
              int attempt = resolves.incrementAndGet();
              return attempt == 1 ? new InetAddress[] {publicIp} : new InetAddress[] {rebound};
            },
            (uri, pinnedAddress, timeout, maxBodyBytes) -> {
              requested.set(uri);
              pinned.set(pinnedAddress);
              return HttpExchange.ok(OPENAPI_BODY.getBytes(StandardCharsets.UTF_8));
            });

    String body = fetcher.fetch("https://docs.example/openapi.json");

    assertThat(body).isEqualTo(OPENAPI_BODY);
    assertThat(resolves.get()).isEqualTo(1);
    assertThat(pinned.get()).isEqualTo(publicIp);
    assertThat(requested.get().getHost()).isEqualTo("docs.example");
  }

  @Test
  void rejectsRedirectFromPublicUrlToMetadataAddress() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {8, 8, 8, 8});
    List<URI> requested = new ArrayList<>();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> {
              if ("docs.example".equals(host)) {
                return new InetAddress[] {publicIp};
              }
              return InetAddress.getAllByName(host);
            },
            (uri, pinnedAddress, timeout, maxBodyBytes) -> {
              requested.add(uri);
              return new HttpExchange(302, "http://169.254.169.254/latest/meta-data", new byte[0]);
            });

    assertThatThrownBy(() -> fetcher.fetch("https://docs.example/openapi.json"))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class);
    assertThat(requested).containsExactly(URI.create("https://docs.example/openapi.json"));
  }

  @Test
  void rejectsRedirectToFileScheme() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {8, 8, 8, 8});
    List<URI> requested = new ArrayList<>();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> new InetAddress[] {publicIp},
            (uri, pinnedAddress, timeout, maxBodyBytes) -> {
              requested.add(uri);
              return new HttpExchange(302, "file:/tmp/openapi.json", new byte[0]);
            });

    assertThatThrownBy(() -> fetcher.fetch("https://docs.example/openapi.json"))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class);
    assertThat(requested).containsExactly(URI.create("https://docs.example/openapi.json"));
  }

  @Test
  void rejectsTooManyRedirectHops() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {1, 1, 1, 1});
    AtomicInteger hops = new AtomicInteger();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> new InetAddress[] {publicIp},
            (uri, pinnedAddress, timeout, maxBodyBytes) -> {
              hops.incrementAndGet();
              return new HttpExchange(302, "https://docs.example/hop-" + hops.get(), new byte[0]);
            });

    assertThatThrownBy(() -> fetcher.fetch("https://docs.example/openapi.json"))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class)
        .hasMessageContaining("redirect");
    assertThat(hops.get()).isGreaterThan(1);
  }

  @Test
  void rejectsRedirectMissingLocation() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {1, 1, 1, 1});
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> new InetAddress[] {publicIp},
            (uri, pinnedAddress, timeout, maxBodyBytes) -> new HttpExchange(302, null, new byte[0]));

    assertThatThrownBy(() -> fetcher.fetch("https://docs.example/openapi.json"))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class)
        .hasMessageContaining("Location");
  }

  @Test
  void rejectsChunkedBodyWhenHugeChunkSizeWouldOverflowCap() {
    byte[] chunked =
        ("1\r\n" + "x\r\n" + "7fffffff\r\n").getBytes(StandardCharsets.ISO_8859_1);

    assertThatThrownBy(
            () -> SsrfSafeUrlFetcher.readChunked(new ByteArrayInputStream(chunked), 16))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class)
        .hasMessageContaining("size");
  }

  @Test
  void rejectsNegativeChunkSize() {
    byte[] chunked = ("-1\r\n").getBytes(StandardCharsets.ISO_8859_1);

    assertThatThrownBy(
            () -> SsrfSafeUrlFetcher.readChunked(new ByteArrayInputStream(chunked), 16))
        .isInstanceOf(java.io.IOException.class)
        .hasMessageContaining("chunk");
  }

  @Test
  void stripsIpv6BracketsFromUriHostBeforeResolveAndHostFormatting() {
    URI loopback = URI.create("http://[::1]/openapi.json");
    URI publicIpv6 = URI.create("https://[2001:4860:4860::8888]:8443/openapi.json");

    assertThat(loopback.getHost()).isEqualTo("[::1]");
    assertThat(SsrfSafeUrlFetcher.uriHost(loopback)).isEqualTo("::1");
    assertThat(SsrfSafeUrlFetcher.hostHeader(loopback)).isEqualTo("[::1]");
    assertThat(SsrfSafeUrlFetcher.uriHost(publicIpv6)).isEqualTo("2001:4860:4860::8888");
    assertThat(SsrfSafeUrlFetcher.hostHeader(publicIpv6))
        .isEqualTo("[2001:4860:4860::8888]:8443");
    assertThat(SsrfSafeUrlFetcher.hostHeader(URI.create("https://docs.example/openapi.json")))
        .isEqualTo("docs.example");
  }

  @Test
  void resolvesUnbracketedIpv6LiteralAndStillRejectsLoopback() throws Exception {
    AtomicReference<String> resolvedHost = new AtomicReference<>();
    AtomicBoolean httpCalled = new AtomicBoolean();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> {
              resolvedHost.set(host);
              return InetAddress.getAllByName(host);
            },
            recordingHttp(httpCalled, OPENAPI_BODY));

    assertThatThrownBy(() -> fetcher.fetch("http://[::1]/openapi.json"))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class);
    assertThat(resolvedHost.get()).isEqualTo("::1");
    assertThat(httpCalled).isFalse();
  }

  @Test
  void allowsPublicIpv6LiteralUsingUnbracketedResolverHost() throws Exception {
    InetAddress publicIpv6 =
        InetAddress.getByAddress(
            new byte[] {
              0x20, 0x01, 0x48, 0x60, 0x48, 0x60, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0x88, (byte) 0x88
            });
    AtomicReference<String> resolvedHost = new AtomicReference<>();
    SsrfSafeUrlFetcher fetcher =
        fetcher(
            host -> {
              resolvedHost.set(host);
              return new InetAddress[] {publicIpv6};
            },
            (uri, pinnedAddress, timeout, maxBodyBytes) ->
                HttpExchange.ok(OPENAPI_BODY.getBytes(StandardCharsets.UTF_8)));

    assertThat(fetcher.fetch("https://[2001:4860:4860::8888]/openapi.json")).isEqualTo(OPENAPI_BODY);
    assertThat(resolvedHost.get()).isEqualTo("2001:4860:4860::8888");
  }

  @Test
  void rejectsBodyLargerThanConfiguredLimit() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {8, 8, 8, 8});
    int maxBodyBytes = 16;
    SsrfSafeUrlFetcher fetcher =
        new SsrfSafeUrlFetcher(
            TIMEOUT,
            maxBodyBytes,
            host -> new InetAddress[] {publicIp},
            (uri, pinnedAddress, timeout, limit) ->
                HttpExchange.ok("0123456789abcdefX".getBytes(StandardCharsets.UTF_8)));

    assertThatThrownBy(() -> fetcher.fetch("https://docs.example/openapi.json"))
        .isInstanceOf(SsrfSafeUrlFetcher.FetchException.class)
        .hasMessageContaining("size");
  }

  @Test
  void defaultConstructorUsesTenSecondTimeoutAndTwoMebibyteLimit() throws Exception {
    InetAddress publicIp = InetAddress.getByAddress(new byte[] {1, 1, 1, 1});
    List<Object> seen = new ArrayList<>();
    SsrfSafeUrlFetcher fetcher =
        new SsrfSafeUrlFetcher(
            host -> new InetAddress[] {publicIp},
            (uri, pinnedAddress, timeout, maxBodyBytes) -> {
              seen.add(timeout);
              seen.add(maxBodyBytes);
              return HttpExchange.ok(OPENAPI_BODY.getBytes(StandardCharsets.UTF_8));
            });

    assertThat(fetcher.fetch("https://docs.example/spec.json")).isEqualTo(OPENAPI_BODY);
    assertThat(seen).containsExactly(Duration.ofSeconds(10), 2 * 1024 * 1024);
  }

  private static SsrfSafeUrlFetcher fetcher(
      SsrfSafeUrlFetcher.HostResolver resolver, SsrfSafeUrlFetcher.HttpGetter http) {
    return new SsrfSafeUrlFetcher(TIMEOUT, MAX_BODY_BYTES, resolver, http);
  }

  private static SsrfSafeUrlFetcher.HttpGetter recordingHttp(AtomicBoolean called, String body) {
    return (uri, pinnedAddress, timeout, maxBodyBytes) -> {
      called.set(true);
      return HttpExchange.ok(body.getBytes(StandardCharsets.UTF_8));
    };
  }
}
