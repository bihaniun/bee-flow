package org.ubee.beeflow.engine.imf;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class ImfContextTest {

  @Test
  void requestDataIsImmutableSnapshot() {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.parse("2026-01-01T00:00:00Z"), "caller"),
        Map.of("amount", 100));
    assertEquals(100, ctx.getRequestData().get("amount"));
    assertThrows(UnsupportedOperationException.class, () -> ctx.getRequestData().put("x", 1));
  }

  @Test
  void mergeEnrichedDeepMergesNestedMaps() {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "c"),
        Map.of());
    ctx.mergeEnriched(Map.of("customer", Map.of("id", "C1")));
    ctx.mergeEnriched(Map.of("customer", Map.of("score", 720)));
    @SuppressWarnings("unchecked")
    var customer = (Map<String, Object>) ctx.getEnrichedData().get("customer");
    assertEquals("C1", customer.get("id"));
    assertEquals(720, customer.get("score"));
  }

  @Test
  void parallelMergesDoNotCorruptEnrichedData() throws Exception {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "c"),
        Map.of());
    int n = 50;
    var latch = new CountDownLatch(n);
    try (var pool = Executors.newFixedThreadPool(8)) {
      for (int i = 0; i < n; i++) {
        int idx = i;
        pool.submit(() -> {
          ctx.mergeEnriched(Map.of("k" + idx, idx));
          ctx.appendAudit(new AuditEntry("task-" + idx, "OK", 1L, null));
          latch.countDown();
        });
      }
      latch.await();
    }
    assertEquals(n, ctx.getEnrichedData().size());
    assertEquals(n, ctx.getAuditTrail().size());
  }

  @Test
  void callerMutationAfterMergeDoesNotAffectContext() {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "c"),
        Map.of());
    var nested = new HashMap<String, Object>();
    nested.put("score", 100);
    ctx.mergeEnriched(Map.of("customer", nested));

    nested.put("score", 999);

    @SuppressWarnings("unchecked")
    var customer = (Map<String, Object>) ctx.getEnrichedData().get("customer");
    assertEquals(100, customer.get("score"),
        "inbound aliasing: caller mutation must not bleed into context");
    assertThrows(UnsupportedOperationException.class, () -> customer.put("x", 1),
        "outbound leak: nested map from getEnrichedData() must be unmodifiable");
  }

  @Test
  void parallelMergesIntoSameNestedKeyProduceAllEntries() throws Exception {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "c"),
        Map.of());
    int n = 50;
    var latch = new CountDownLatch(n);
    List<Future<?>> futures = new ArrayList<>();
    try (var pool = Executors.newFixedThreadPool(8)) {
      for (int i = 0; i < n; i++) {
        int idx = i;
        futures.add(pool.submit(() -> {
          ctx.mergeEnriched(Map.of("customer", Map.of("f" + idx, idx)));
          latch.countDown();
        }));
      }
    }

    assertTrue(latch.await(10, TimeUnit.SECONDS),
        "not all tasks completed within 10 s");
    for (var f : futures) {
      f.get(10, TimeUnit.SECONDS);
    }

    @SuppressWarnings("unchecked")
    var customer = (Map<String, Object>) ctx.getEnrichedData().get("customer");
    assertEquals(n, customer.size(),
        "every thread's nested entry must survive concurrent deep-merge");
  }

  @Test
  void patchWithNestedNullIsRejectedAtomically() {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "c"),
        Map.of());
    ctx.mergeEnriched(Map.of("existing", "value"));

    var inner = new HashMap<String, Object>();
    inner.put("nested", null);
    var patch = new HashMap<String, Object>();
    patch.put("a", "ok");
    patch.put("b", inner);

    var ex = assertThrows(IllegalArgumentException.class, () -> ctx.mergeEnriched(patch));
    assertTrue(ex.getMessage().contains("b.nested"),
        "exception message should name the offending key path");
    assertEquals(1, ctx.getEnrichedData().size(),
        "rejected patch must leave enrichedData unchanged (atomic rejection)");
    assertFalse(ctx.getEnrichedData().containsKey("a"));
  }

  @Test
  void nullHeaderIsRejected() {
    assertThrows(NullPointerException.class,
        () -> ImfContext.create(null, Map.of()));
  }

  @Test
  void requestDataAllowsNullValues() {
    var payload = new HashMap<String, Object>();
    payload.put("amount", 100);
    payload.put("optionalNote", null);

    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "caller"),
        payload);

    assertEquals(100, ctx.getRequestData().get("amount"));
    assertTrue(ctx.getRequestData().containsKey("optionalNote"));
    assertNull(ctx.getRequestData().get("optionalNote"));
    assertThrows(UnsupportedOperationException.class, () -> ctx.getRequestData().put("x", 1));
  }

  @Test
  void callerMutationOfListAfterMergeDoesNotAffectContext() {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "c"),
        Map.of());
    var innerMap = new HashMap<String, Object>();
    innerMap.put("id", "A1");
    var accounts = new ArrayList<Object>();
    accounts.add(innerMap);
    ctx.mergeEnriched(Map.of("accounts", accounts));

    accounts.add("extra");
    innerMap.put("id", "HACKED");

    @SuppressWarnings("unchecked")
    var stored = (List<Object>) ctx.getEnrichedData().get("accounts");
    assertEquals(1, stored.size(),
        "caller adding to list must not affect context");
    @SuppressWarnings("unchecked")
    var storedMap = (Map<String, Object>) stored.get(0);
    assertEquals("A1", storedMap.get("id"),
        "caller mutating map inside list must not affect context");
    assertThrows(UnsupportedOperationException.class, () -> stored.add("x"),
        "list from getEnrichedData() must be unmodifiable");
  }

  @Test
  void patchWithNullListElementIsRejectedAtomically() {
    var ctx = ImfContext.create(
        new ImfHeader("tx-1", "loan", "1", Instant.now(), "c"),
        Map.of());
    ctx.mergeEnriched(Map.of("existing", "value"));

    var list = new ArrayList<>();
    list.add("ok");
    list.add(null);
    var patch = new HashMap<String, Object>();
    patch.put("accounts", list);
    patch.put("other", "fine");

    var ex = assertThrows(IllegalArgumentException.class, () -> ctx.mergeEnriched(patch));
    assertTrue(ex.getMessage().contains("accounts[1]"),
        "exception message should name the indexed path");
    assertEquals(1, ctx.getEnrichedData().size(),
        "rejected patch must leave enrichedData unchanged");
    assertFalse(ctx.getEnrichedData().containsKey("accounts"));
  }

  @Test
  void toMapReturnsUnmodifiableCanonicalEnvelopeForTransforms() {
    Instant ts = Instant.parse("2026-12-03T10:00:00Z");
    var ctx = ImfContext.create(
        new ImfHeader("tx-42", "loan", "2", ts, "caller-1"),
        Map.of("customerId", "C-9", "amount", 5000));
    ctx.mergeEnriched(Map.of("customer", Map.of("score", 740)));

    Map<String, Object> view = ctx.toMap();

    assertEquals(3, view.size());
    @SuppressWarnings("unchecked")
    Map<String, Object> header = (Map<String, Object>) view.get("header");
    assertEquals("tx-42", header.get("transactionId"));
    assertEquals("loan", header.get("workflowId"));
    assertEquals("2", header.get("workflowVersion"));
    assertEquals("2026-12-03T10:00:00Z", header.get("timestamp"));
    assertEquals("caller-1", header.get("callerId"));
    assertEquals(ctx.getRequestData(), view.get("requestData"));
    assertEquals(ctx.getEnrichedData(), view.get("enrichedData"));
    assertThrows(UnsupportedOperationException.class, () -> view.put("extra", 1));
    assertThrows(UnsupportedOperationException.class, () -> header.put("extra", 1));
  }
}
