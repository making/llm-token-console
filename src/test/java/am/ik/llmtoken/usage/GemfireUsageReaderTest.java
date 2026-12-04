package am.ik.llmtoken.usage;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import am.ik.llmtoken.gemfire.GemfireCluster;
import am.ik.llmtoken.gemfire.GemfireException;
import am.ik.llmtoken.gemfire.GemfireSettings;
import am.ik.llmtoken.gemfire.MockGemfireServer;
import am.ik.llmtoken.gemfire.v1.proto.QueryRequest;
import am.ik.llmtoken.gemfire.v1.proto.QueryRow;
import am.ik.llmtoken.gemfire.v1.proto.QueryValue;
import am.ik.llmtoken.gemfire.v1.proto.Value;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The dashboard's queries against a GemFire service in process: the exact OQL, the
 * parameters (the route always one of them), and the int32/int64 reading of a clustered
 * sum.
 */
class GemfireUsageReaderTest {

	private static final String DAILY = "sluice_llm_usage_daily";

	private static final String DETAIL = "sluice_llm_usage";

	private static final String ROUTE = "making.llm.example.com";

	private static final UsageRange RANGE = new UsageRange(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 2),
			UsageRange.Preset.SEVEN_DAYS);

	private static GemfireCluster cluster(MockGemfireServer server) {
		return GemfireCluster.open(GemfireSettings.builder()
			.label("test")
			.servers(List.of(server.address()))
			.timeout(Duration.ofSeconds(2))
			.build());
	}

	private static QueryValue string(String value) {
		return QueryValue.newBuilder().setString(value).build();
	}

	private static QueryValue int32(int value) {
		return QueryValue.newBuilder().setInt32(value).build();
	}

	private static QueryValue int64(long value) {
		return QueryValue.newBuilder().setInt64(value).build();
	}

	@Test
	void dailyQueryIsPinnedToTheRouteAndReadsBothSumWidths() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DAILY)) {
			AtomicReference<QueryRequest> seen = new AtomicReference<>();
			server.onQuery(seen::set);
			server.queryAnswer(List.of(),
					List.of(QueryRow.newBuilder()
						.addFields(string("2026-12-02"))
						.addFields(string(ROUTE))
						.addFields(string("anthropic"))
						.addFields(string("m1"))
						.addFields(string("c1"))
						.addFields(int32(5))
						.addFields(int32(1))
						.addFields(int32(570))
						.addFields(int32(1493))
						.addFields(int32(54528))
						.addFields(int32(21245))
						.build(),
							QueryRow.newBuilder()
								.addFields(string("2026-12-01"))
								.addFields(string(ROUTE))
								.addFields(string("openai"))
								.addFields(string("m2"))
								.addFields(string("c2"))
								.addFields(int64(6_000_000_000L))
								.addFields(int64(7_000_000_000L))
								.addFields(int64(8_000_000_000L))
								.addFields(int64(9_000_000_000L))
								.addFields(int64(10_000_000_000L))
								.addFields(int64(11_000_000_000L))
								.build()));
			try (GemfireCluster cluster = cluster(server)) {
				List<DailyRow> rows = new GemfireUsageReader(cluster, DAILY, DETAIL).daily(RANGE, ROUTE);

				assertThat(seen.get().getQuery()).isEqualTo(UsageQueries.daily(DAILY));
				assertThat(seen.get().getQuery()).contains("AND d.route = $3");
				assertThat(seen.get().getParametersList()).extracting(Value::getString)
					.containsExactly("2026-11-26", "2026-12-02", ROUTE);
				assertThat(rows).containsExactly(
						new DailyRow("2026-12-02", ROUTE, "anthropic", "m1", "c1", 5, 1, 570, 1493, 54528, 21245),
						new DailyRow("2026-12-01", ROUTE, "openai", "m2", "c2", 6_000_000_000L, 7_000_000_000L,
								8_000_000_000L, 9_000_000_000L, 10_000_000_000L, 11_000_000_000L));
			}
		}
	}

	@Test
	void anEmptyAnswerIsNoRows() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DAILY); GemfireCluster cluster = cluster(server)) {
			server.queryAnswer(List.of("day"), List.of());
			assertThat(new GemfireUsageReader(cluster, DAILY, DETAIL).daily(RANGE, ROUTE)).isEmpty();
		}
	}

	@Test
	void anUnavailableClusterIsAGemfireException() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DAILY); GemfireCluster cluster = cluster(server)) {
			server.unavailable(true);
			assertThatThrownBy(() -> new GemfireUsageReader(cluster, DAILY, DETAIL).daily(RANGE, ROUTE))
				.isInstanceOf(GemfireException.class);
		}
	}

	@Test
	void hourlyByGroupsByTheDimensionHourAndOutcome() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DETAIL)) {
			AtomicReference<QueryRequest> seen = new AtomicReference<>();
			server.onQuery(seen::set);
			server.queryAnswer(List.of(),
					List.of(QueryRow.newBuilder()
						.addFields(string("m1"))
						.addFields(string("complete"))
						.addFields(int64(498948))
						.addFields(int32(5))
						.addFields(int32(10))
						.addFields(int32(20))
						.addFields(int32(30))
						.addFields(int32(40))
						.addFields(int32(4500))
						.build()));
			Instant end = Instant.parse("2026-12-02T12:00:00Z");
			HourlyWindow window = new HourlyWindow(6, end.minusSeconds(6 * 3600), end);
			try (GemfireCluster cluster = cluster(server)) {
				List<HourlyDimensionRow> rows = new GemfireUsageReader(cluster, DAILY, DETAIL).hourlyBy(window,
						Dimension.MODEL, ROUTE);

				assertThat(seen.get().getQuery()).isEqualTo(UsageQueries.hourlyBy(DETAIL, Dimension.MODEL));
				assertThat(seen.get().getQuery()).contains("AND r.route = $3")
					.contains("GROUP BY r.model, r.outcome, r.started_at / 3600000");
				assertThat(seen.get().getParametersList()).hasSize(3);
				assertThat(seen.get().getParametersList().get(2).getString()).isEqualTo(ROUTE);
				assertThat(rows)
					.containsExactly(new HourlyDimensionRow("m1", "complete", 498948, 5, 10, 20, 30, 40, 4500));
			}
		}
	}

	@Test
	void hourlyGroupsByHourAndOutcome() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DETAIL)) {
			AtomicReference<QueryRequest> seen = new AtomicReference<>();
			server.onQuery(seen::set);
			server.queryAnswer(List.of(),
					List.of(QueryRow.newBuilder()
						.addFields(int64(498948))
						.addFields(string("complete"))
						.addFields(string("anthropic"))
						.addFields(int32(5))
						.addFields(int32(10))
						.addFields(int32(20))
						.addFields(int32(30))
						.addFields(int32(40))
						.addFields(int32(4_500))
						.addFields(int32(2_000))
						.build(),
							QueryRow.newBuilder()
								.addFields(int64(498948))
								.addFields(string("cut"))
								.addFields(string("openai"))
								.addFields(int32(1))
								.addFields(int32(0))
								.addFields(int32(0))
								.addFields(int32(0))
								.addFields(int32(0))
								.addFields(int64(599_919))
								.addFields(int64(599_919))
								.build()));
			Instant end = Instant.parse("2026-12-02T12:00:00Z");
			HourlyWindow window = new HourlyWindow(6, end.minusSeconds(6 * 3600), end);
			try (GemfireCluster cluster = cluster(server)) {
				List<HourlyRow> rows = new GemfireUsageReader(cluster, DAILY, DETAIL).hourly(window, ROUTE, null, null);

				assertThat(seen.get().getQuery()).isEqualTo(UsageQueries.hourly(DETAIL, false, false));
				assertThat(seen.get().getQuery()).contains("AND r.route = $3")
					.contains("GROUP BY r.started_at / 3600000, r.outcome, r.api");
				assertThat(seen.get().getParametersList()).hasSize(3);
				assertThat(seen.get().getParametersList().get(2).getString()).isEqualTo(ROUTE);
				assertThat(rows).containsExactly(
						new HourlyRow(498948, "complete", "anthropic", 5, 10, 20, 30, 40, 4_500, 2_000),
						new HourlyRow(498948, "cut", "openai", 1, 0, 0, 0, 0, 599_919, 599_919));
			}
		}
	}

	@Test
	void outcomesGroupByOutcomeAndPinTheRoute() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DETAIL)) {
			AtomicReference<QueryRequest> seen = new AtomicReference<>();
			server.onQuery(seen::set);
			server.queryAnswer(List.of(),
					List.of(QueryRow.newBuilder()
						.addFields(string("complete"))
						.addFields(int32(14))
						.addFields(int64(3_000_000_000L))
						.addFields(int32(5))
						.addFields(int32(7))
						.addFields(int32(9))
						.addFields(int64(84_000))
						.addFields(int32(12_000))
						.build(),
							QueryRow.newBuilder()
								.addFields(string("cut"))
								.addFields(int32(1))
								.addFields(int32(0))
								.addFields(int32(0))
								.addFields(int32(0))
								.addFields(int32(0))
								.addFields(int64(599_919))
								.addFields(int64(599_919))
								.build()));
			try (GemfireCluster cluster = cluster(server)) {
				List<OutcomeRow> rows = new GemfireUsageReader(cluster, DAILY, DETAIL).outcomes(RANGE, ROUTE, null,
						null);

				assertThat(seen.get().getQuery()).isEqualTo(UsageQueries.outcomes(DETAIL, false, false));
				assertThat(seen.get().getQuery()).contains("AND r.route = $3").contains("GROUP BY r.outcome");
				assertThat(seen.get().getParametersList()).hasSize(3);
				assertThat(seen.get().getParametersList().get(2).getString()).isEqualTo(ROUTE);
				assertThat(rows).containsExactly(
						new OutcomeRow("complete", 14, 3_000_000_000L, 5, 7, 9, 84_000, 12_000),
						new OutcomeRow("cut", 1, 0, 0, 0, 0, 599_919, 599_919));
			}
		}
	}

	@Test
	void latencyBucketsTheWindowBySecondAndCarriesTheFilter() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DETAIL)) {
			AtomicReference<QueryRequest> seen = new AtomicReference<>();
			server.onQuery(seen::set);
			server.queryAnswer(List.of(),
					List.of(QueryRow.newBuilder()
						.addFields(int32(2))
						.addFields(int32(66))
						.addFields(int64(158_400))
						.addFields(int32(2_999))
						.build(),
							QueryRow.newBuilder()
								.addFields(int64(599))
								.addFields(int32(1))
								.addFields(int64(599_919))
								.addFields(int64(599_919))
								.build()));
			Instant end = Instant.parse("2026-12-02T12:00:00Z");
			HourlyWindow window = new HourlyWindow(24, end.minusSeconds(24 * 3600), end);
			try (GemfireCluster cluster = cluster(server)) {
				List<LatencyRow> rows = new GemfireUsageReader(cluster, DAILY, DETAIL).latency(window, ROUTE, "m1",
						null);

				assertThat(seen.get().getQuery()).isEqualTo(UsageQueries.latency(DETAIL, true, false));
				assertThat(seen.get().getQuery()).contains("AND r.route = $3 AND r.model = $4")
					.contains("GROUP BY r.duration_ms / 1000");
				assertThat(seen.get().getParametersList()).hasSize(4);
				assertThat(seen.get().getParametersList().get(2).getString()).isEqualTo(ROUTE);
				assertThat(seen.get().getParametersList().get(3).getString()).isEqualTo("m1");
				assertThat(rows).containsExactly(new LatencyRow(2, 66, 158_400, 2_999),
						new LatencyRow(599, 1, 599_919, 599_919));
			}
		}
	}

	@Test
	void recentPinsTheRouteAndDecodesEveryTokenKind() throws Exception {
		try (MockGemfireServer server = new MockGemfireServer(DETAIL)) {
			AtomicReference<QueryRequest> seen = new AtomicReference<>();
			server.onQuery(seen::set);
			server.queryAnswer(List.of(),
					List.of(QueryRow.newBuilder()
						.addFields(int64(1796207951476L))
						.addFields(string(ROUTE))
						.addFields(string("anthropic"))
						.addFields(string("m1"))
						.addFields(string("complete"))
						.addFields(int32(200))
						.addFields(int64(5205))
						.addFields(int64(250))
						.addFields(int64(358))
						.addFields(int64(10))
						.addFields(int64(20))
						.addFields(string("/v1/messages"))
						.build()));
			try (GemfireCluster cluster = cluster(server)) {
				List<RequestRow> rows = new GemfireUsageReader(cluster, DAILY, DETAIL).recent(RANGE, ROUTE, null,
						"complete");

				String oql = seen.get().getQuery();
				assertThat(oql).contains("WHERE r.started_at >= $1 AND r.started_at < $2");
				assertThat(oql).contains("AND r.route = $3 AND r.outcome = $4");
				assertThat(oql).contains("ORDER BY r.started_at DESC LIMIT 51");
				assertThat(seen.get().getParametersList()).hasSize(4);
				assertThat(seen.get().getParametersList().get(2).getString()).isEqualTo(ROUTE);
				assertThat(seen.get().getParametersList().get(3).getString()).isEqualTo("complete");
				assertThat(rows).containsExactly(new RequestRow(1796207951476L, ROUTE, "anthropic", "m1", "complete",
						200, 5205, 250, 358, 10, 20, "/v1/messages"));
			}
		}
	}

}
