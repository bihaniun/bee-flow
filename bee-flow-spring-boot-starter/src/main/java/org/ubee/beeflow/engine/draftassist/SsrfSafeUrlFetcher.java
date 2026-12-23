package org.ubee.beeflow.engine.draftassist;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

public class SsrfSafeUrlFetcher {

  public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);
  public static final int DEFAULT_MAX_BODY_BYTES = 2 * 1024 * 1024;

  private static final int MAX_REDIRECTS = 5;
  private static final int MAX_HEADER_BYTES = 64 * 1024;
  private static final String HTTP = "http";
  private static final String HTTPS = "https";
  private static final String CRLF = "\r\n";

  private final Duration timeout;
  private final int maxBodyBytes;
  private final HostResolver hostResolver;
  private final HttpGetter httpGetter;

  public SsrfSafeUrlFetcher() {
    this(DEFAULT_TIMEOUT, DEFAULT_MAX_BODY_BYTES);
  }

  public SsrfSafeUrlFetcher(Duration timeout, int maxBodyBytes) {
    this(timeout, maxBodyBytes, InetAddress::getAllByName, null);
  }

  public SsrfSafeUrlFetcher(HostResolver hostResolver, HttpGetter httpGetter) {
    this(DEFAULT_TIMEOUT, DEFAULT_MAX_BODY_BYTES, hostResolver, httpGetter);
  }

  public SsrfSafeUrlFetcher(
      Duration timeout, int maxBodyBytes, HostResolver hostResolver, HttpGetter httpGetter) {
    this.timeout = Objects.requireNonNull(timeout, "timeout");
    if (maxBodyBytes <= 0) {
      throw new IllegalArgumentException("maxBodyBytes must be positive");
    }
    this.maxBodyBytes = maxBodyBytes;
    this.hostResolver = Objects.requireNonNull(hostResolver, "hostResolver");
    this.httpGetter = httpGetter == null ? new PinnedHttpGetter() : httpGetter;
  }

  public String fetch(String url) {
    URI current = parseHttpUri(url);
    for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
      InetAddress pinned = assertPublicTarget(current);
      HttpExchange exchange = send(current, pinned);
      if (isRedirect(exchange.status())) {
        current = resolveRedirect(current, exchange.location());
        continue;
      }
      if (exchange.status() < 200 || exchange.status() >= 300) {
        throw new FetchException("URL fetch failed with HTTP " + exchange.status());
      }
      byte[] body = exchange.body() == null ? new byte[0] : exchange.body();
      if (body.length > maxBodyBytes) {
        throw new FetchException("response body exceeds size limit of " + maxBodyBytes + " bytes");
      }
      return new String(body, StandardCharsets.UTF_8);
    }
    throw new FetchException("too many redirects");
  }

  private URI parseHttpUri(String url) {
    if (url == null || url.isBlank()) {
      throw new FetchException("URL is required");
    }
    final URI uri;
    try {
      uri = URI.create(url.trim());
    } catch (IllegalArgumentException e) {
      throw new FetchException("URL is malformed", e);
    }
    String scheme = uri.getScheme();
    if (scheme == null) {
      throw new FetchException("URL scheme must be http or https");
    }
    String normalized = scheme.toLowerCase(Locale.ROOT);
    if (!HTTP.equals(normalized) && !HTTPS.equals(normalized)) {
      throw new FetchException("URL scheme must be http or https");
    }
    if (uri.getHost() == null || uri.getHost().isBlank()) {
      throw new FetchException("URL host is required");
    }
    return uri;
  }

  private InetAddress assertPublicTarget(URI uri) {
    parseHttpUri(uri.toString());
    InetAddress[] addresses;
    try {
      addresses = hostResolver.resolve(uriHost(uri));
    } catch (UnknownHostException e) {
      throw new FetchException("unable to resolve host", e);
    }
    if (addresses == null || addresses.length == 0) {
      throw new FetchException("unable to resolve host");
    }
    for (InetAddress address : addresses) {
      if (isBlocked(address)) {
        throw new FetchException("URL resolves to a blocked address");
      }
    }
    return addresses[0];
  }

  private static boolean isBlocked(InetAddress address) {
    if (address == null) {
      return true;
    }
    InetAddress normalized = unwrapIpv4Mapped(address);
    if (normalized.isAnyLocalAddress()
        || normalized.isLoopbackAddress()
        || normalized.isLinkLocalAddress()
        || normalized.isSiteLocalAddress()
        || normalized.isMulticastAddress()) {
      return true;
    }
    byte[] bytes = normalized.getAddress();
    return bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
  }

  private static InetAddress unwrapIpv4Mapped(InetAddress address) {
    byte[] bytes = address.getAddress();
    if (bytes.length != 16) {
      return address;
    }
    for (int i = 0; i < 10; i++) {
      if (bytes[i] != 0) {
        return address;
      }
    }
    if (bytes[10] != (byte) 0xff || bytes[11] != (byte) 0xff) {
      return address;
    }
    try {
      return InetAddress.getByAddress(new byte[] {bytes[12], bytes[13], bytes[14], bytes[15]});
    } catch (UnknownHostException e) {
      return address;
    }
  }

  private HttpExchange send(URI uri, InetAddress pinned) {
    try {
      HttpExchange exchange = httpGetter.get(uri, pinned, timeout, maxBodyBytes);
      if (exchange == null) {
        throw new FetchException("URL fetch returned no response");
      }
      return exchange;
    } catch (FetchException e) {
      throw e;
    } catch (IOException e) {
      throw new FetchException("URL fetch failed", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new FetchException("URL fetch interrupted", e);
    }
  }

  private static URI resolveRedirect(URI current, String location) {
    if (location == null || location.isBlank()) {
      throw new FetchException("redirect is missing Location");
    }
    try {
      return current.resolve(location);
    } catch (IllegalArgumentException e) {
      throw new FetchException("redirect Location is malformed", e);
    }
  }

  private static boolean isRedirect(int status) {
    return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
  }

  @FunctionalInterface
  public interface HostResolver {
    InetAddress[] resolve(String host) throws UnknownHostException;
  }

  @FunctionalInterface
  public interface HttpGetter {
    HttpExchange get(URI uri, InetAddress pinnedAddress, Duration timeout, int maxBodyBytes)
        throws IOException, InterruptedException;
  }

  public record HttpExchange(int status, String location, byte[] body) {
    public static HttpExchange ok(byte[] body) {
      return new HttpExchange(200, null, body);
    }
  }

  public static final class FetchException extends RuntimeException {
    public FetchException(String message) {
      super(message);
    }

    public FetchException(String message, Throwable cause) {
      super(message, cause);
    }
  }

  private final class PinnedHttpGetter implements HttpGetter {
    @Override
    public HttpExchange get(URI uri, InetAddress pinnedAddress, Duration requestTimeout, int limit)
        throws IOException {
      Objects.requireNonNull(pinnedAddress, "pinnedAddress");
      int timeoutMs = timeoutMillis(requestTimeout);
      boolean https = HTTPS.equalsIgnoreCase(uri.getScheme());
      int port = uri.getPort() == -1 ? (https ? 443 : 80) : uri.getPort();
      try (Socket socket = openPinnedSocket(https, uriHost(uri), pinnedAddress, port, timeoutMs)) {
        OutputStream out = socket.getOutputStream();
        out.write(requestBytes(uri));
        out.flush();
        return readExchange(socket.getInputStream(), limit);
      }
    }

    private Socket openPinnedSocket(
        boolean https, String originalHost, InetAddress pinned, int port, int timeoutMs)
        throws IOException {
      Socket plain = new Socket();
      try {
        plain.connect(new InetSocketAddress(pinned, port), timeoutMs);
        plain.setSoTimeout(timeoutMs);
        if (!https) {
          return plain;
        }
        SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket ssl = (SSLSocket) factory.createSocket(plain, originalHost, port, true);
        SSLParameters parameters = ssl.getSSLParameters();
        parameters.setEndpointIdentificationAlgorithm("HTTPS");
        if (!isIpLiteral(originalHost)) {
          parameters.setServerNames(List.of(new SNIHostName(originalHost)));
        }
        ssl.setSSLParameters(parameters);
        ssl.startHandshake();
        HostnameVerifier verifier = HttpsURLConnection.getDefaultHostnameVerifier();
        if (!verifier.verify(originalHost, ssl.getSession())) {
          ssl.close();
          throw new IOException("HTTPS hostname verification failed for " + originalHost);
        }
        return ssl;
      } catch (IOException | RuntimeException e) {
        plain.close();
        throw e;
      }
    }
  }

  private static byte[] requestBytes(URI uri) {
    String path = uri.getRawPath();
    if (path == null || path.isEmpty()) {
      path = "/";
    }
    if (uri.getRawQuery() != null) {
      path = path + "?" + uri.getRawQuery();
    }
    StringBuilder request = new StringBuilder();
    request.append("GET ").append(path).append(" HTTP/1.1").append(CRLF);
    request.append("Host: ").append(hostHeader(uri)).append(CRLF);
    request.append("Accept: application/json, application/yaml, text/yaml, */*").append(CRLF);
    request.append("Connection: close").append(CRLF);
    request.append(CRLF);
    return request.toString().getBytes(StandardCharsets.US_ASCII);
  }

  static String uriHost(URI uri) {
    String host = uri.getHost();
    if (host != null && host.length() >= 2 && host.charAt(0) == '[' && host.charAt(host.length() - 1) == ']') {
      return host.substring(1, host.length() - 1);
    }
    return host;
  }

  static String hostHeader(URI uri) {
    String host = uriHost(uri);
    if (host.indexOf(':') >= 0) {
      host = "[" + host + "]";
    }
    int port = uri.getPort();
    boolean https = HTTPS.equalsIgnoreCase(uri.getScheme());
    int defaultPort = https ? 443 : 80;
    if (port != -1 && port != defaultPort) {
      return host + ":" + port;
    }
    return host;
  }

  private static boolean isIpLiteral(String host) {
    if (host.indexOf(':') >= 0) {
      return true;
    }
    for (int i = 0; i < host.length(); i++) {
      char c = host.charAt(i);
      if (c != '.' && (c < '0' || c > '9')) {
        return false;
      }
    }
    return host.indexOf('.') >= 0;
  }

  private static int timeoutMillis(Duration timeout) {
    long millis = timeout.toMillis();
    if (millis <= 0) {
      return 1;
    }
    return millis > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) millis;
  }

  private static HttpExchange readExchange(InputStream in, int limit) throws IOException {
    String statusLine = readLine(in, MAX_HEADER_BYTES);
    int status = parseStatus(statusLine);
    Map<String, String> headers = readHeaders(in);
    byte[] body = readBody(in, headers, limit);
    return new HttpExchange(status, headers.get("location"), body);
  }

  private static int parseStatus(String statusLine) throws IOException {
    String[] parts = statusLine.split(" ", 3);
    if (parts.length < 2) {
      throw new IOException("malformed HTTP status line");
    }
    try {
      return Integer.parseInt(parts[1]);
    } catch (NumberFormatException e) {
      throw new IOException("malformed HTTP status line", e);
    }
  }

  private static Map<String, String> readHeaders(InputStream in) throws IOException {
    Map<String, String> headers = new LinkedHashMap<>();
    int consumed = 0;
    while (true) {
      String line = readLine(in, MAX_HEADER_BYTES - consumed);
      consumed += line.length() + 2;
      if (line.isEmpty()) {
        return headers;
      }
      int colon = line.indexOf(':');
      if (colon <= 0) {
        throw new IOException("malformed HTTP header");
      }
      String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
      String value = line.substring(colon + 1).trim();
      headers.putIfAbsent(name, value);
    }
  }

  private static byte[] readBody(InputStream in, Map<String, String> headers, int limit)
      throws IOException {
    String transferEncoding = headers.get("transfer-encoding");
    if (transferEncoding != null && transferEncoding.toLowerCase(Locale.ROOT).contains("chunked")) {
      return readChunked(in, limit);
    }
    String contentLength = headers.get("content-length");
    if (contentLength != null) {
      int length;
      try {
        length = Integer.parseInt(contentLength);
      } catch (NumberFormatException e) {
        throw new IOException("malformed Content-Length", e);
      }
      if (length < 0) {
        throw new IOException("malformed Content-Length");
      }
      if (length > limit) {
        throw new FetchException("response body exceeds size limit of " + limit + " bytes");
      }
      return in.readNBytes(length);
    }
    return readLimited(in, limit);
  }

  static byte[] readChunked(InputStream in, int limit) throws IOException {
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    while (true) {
      String sizeLine = readLine(in, 64);
      int semicolon = sizeLine.indexOf(';');
      String hex = semicolon >= 0 ? sizeLine.substring(0, semicolon) : sizeLine;
      int size;
      try {
        size = Integer.parseInt(hex.trim(), 16);
      } catch (NumberFormatException e) {
        throw new IOException("malformed chunk size", e);
      }
      if (size < 0) {
        throw new IOException("malformed chunk size");
      }
      if (size == 0) {
        while (!readLine(in, MAX_HEADER_BYTES).isEmpty()) {
          // trailers
        }
        return body.toByteArray();
      }
      if (size > limit - body.size()) {
        throw new FetchException("response body exceeds size limit of " + limit + " bytes");
      }
      body.write(in.readNBytes(size));
      readLine(in, 2);
    }
  }

  private static byte[] readLimited(InputStream body, int limit) throws IOException {
    byte[] buffer = body.readNBytes(limit + 1);
    if (buffer.length > limit) {
      throw new FetchException("response body exceeds size limit of " + limit + " bytes");
    }
    return buffer;
  }

  private static String readLine(InputStream in, int maxBytes) throws IOException {
    ByteArrayOutputStream line = new ByteArrayOutputStream();
    int previous = -1;
    while (true) {
      int next = in.read();
      if (next < 0) {
        if (line.size() == 0 && previous < 0) {
          throw new IOException("unexpected end of HTTP stream");
        }
        break;
      }
      if (previous == '\r' && next == '\n') {
        byte[] bytes = line.toByteArray();
        return new String(bytes, 0, Math.max(0, bytes.length - 1), StandardCharsets.ISO_8859_1);
      }
      line.write(next);
      if (line.size() > maxBytes) {
        throw new IOException("HTTP header line exceeds size limit");
      }
      previous = next;
    }
    return line.toString(StandardCharsets.ISO_8859_1);
  }
}
