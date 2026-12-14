package org.ubee.beeflow.engine.imf;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ImfSliceReaderTest {

  private final ImfSliceReader reader = new ImfSliceReader(new ObjectMapper());

  record LoanRequestSlice(String customerId, BigDecimal amount) {}

  record CustomerSlice(String id, int score) {}

  @Test
  void readsRequestSliceAndIgnoresUnknownFields() {
    ImfContext ctx =
        ImfContext.create(
            new ImfHeader("tx-1", "loan", "1", Instant.now(), "caller"),
            Map.of("customerId", "C-1", "amount", 12500.50, "extraIgnored", "foo"));

    LoanRequestSlice slice = reader.readRequest(ctx, LoanRequestSlice.class);

    assertThat(slice.customerId()).isEqualTo("C-1");
    assertThat(slice.amount()).isEqualByComparingTo("12500.50");
  }

  @Test
  void readsNestedEnrichedSliceByDotPath() {
    ImfContext ctx =
        ImfContext.create(new ImfHeader("tx-1", "loan", "1", Instant.now(), "caller"), Map.of());
    ctx.mergeEnriched(
        Map.of(
            "bureau",
            Map.of("customer", Map.of("id", "C-9", "score", 780, "unusedFlag", true))));

    CustomerSlice slice = reader.readEnriched(ctx, "bureau.customer", CustomerSlice.class);

    assertThat(slice).isNotNull();
    assertThat(slice.id()).isEqualTo("C-9");
    assertThat(slice.score()).isEqualTo(780);
  }

  @Test
  void returnsNullWhenEnrichedPathIsMissingOrNonMap() {
    ImfContext ctx =
        ImfContext.create(new ImfHeader("tx-1", "loan", "1", Instant.now(), "caller"), Map.of());
    ctx.mergeEnriched(Map.of("bureau", "not-a-map"));

    assertThat(reader.readEnriched(ctx, "missing.path", CustomerSlice.class)).isNull();
    assertThat(reader.readEnriched(ctx, "bureau.customer", CustomerSlice.class)).isNull();
  }

  @Test
  void supportsOptionalEnrichedDataPrefix() {
    ImfContext ctx =
        ImfContext.create(new ImfHeader("tx-1", "loan", "1", Instant.now(), "caller"), Map.of());
    ctx.mergeEnriched(Map.of("customer", Map.of("id", "C-2", "score", 690)));

    CustomerSlice slice = reader.readEnriched(ctx, "enrichedData.customer", CustomerSlice.class);

    assertThat(slice).isNotNull();
    assertThat(slice.id()).isEqualTo("C-2");
    assertThat(slice.score()).isEqualTo(690);
  }
}
