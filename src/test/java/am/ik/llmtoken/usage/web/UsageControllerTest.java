package am.ik.llmtoken.usage.web;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import am.ik.llmtoken.AudienceProperties;
import am.ik.llmtoken.gemfire.GemfireException;
import am.ik.llmtoken.token.AudienceResolver;
import am.ik.llmtoken.usage.DailyRow;
import am.ik.llmtoken.usage.Dimension;
import am.ik.llmtoken.usage.HourlyDimensionRow;
import am.ik.llmtoken.usage.HourlyRow;
import am.ik.llmtoken.usage.HourlyWindow;
import am.ik.llmtoken.usage.LatencyRow;
import am.ik.llmtoken.usage.OutcomeRow;
import am.ik.llmtoken.usage.RequestRow;
import am.ik.llmtoken.usage.UsageProperties;
import am.ik.llmtoken.usage.UsageRange;
import am.ik.llmtoken.usage.UsageReader;
import com.samskivert.mustache.Mustache;
import com.samskivert.mustache.Template;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.ui.ExtendedModelMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The pages through the controller and JMustache: the view model of the logged-in user's
 * route rendered to HTML, the forms, the charts, and the empty, unreachable and
 * query-parameter states. A {@code ?route=} parameter is not part of any mapping; the
 * stub reader records the route the controller actually asked for.
 */
class UsageControllerTest {

	private static final String AUDIENCE = "making.llm.example.com";

	private static final UsageRange RANGE = new UsageRange(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 12, 2),
			UsageRange.Preset.SEVEN_DAYS);

	private static final List<DailyRow> ROWS = List.of(
			new DailyRow("2026-11-30", AUDIENCE, "anthropic", "m1", "c1", 10, 1, 100, 200, 300, 400),
			new DailyRow("2026-12-02", AUDIENCE, "openai", "m2", "c1", 5, 0, 50, 60, 0, 0));

	private static final List<OutcomeRow> OUTCOMES = List.of(
			new OutcomeRow("complete", 14, 150, 260, 300, 400, 84_000, 12_000),
			new OutcomeRow("cut", 1, 0, 0, 0, 0, 599_919, 599_919));

	private static final Mustache.Compiler COMPILER = Mustache.compiler().withLoader(new Mustache.TemplateLoader() {
		@Override
		public Reader getTemplate(String name) throws Exception {
			String path = "templates/" + name + ".mustache";
			var stream = UsageControllerTest.class.getClassLoader().getResourceAsStream(path);
			if (stream == null) {
				throw new IOException("no template " + path);
			}
			return new InputStreamReader(stream, StandardCharsets.UTF_8);
		}
	}).emptyStringIsFalse(true);

	private static String render(String template, Map<String, Object> model) {
		var stream = UsageControllerTest.class.getClassLoader()
			.getResourceAsStream("templates/" + template + ".mustache");
		if (stream == null) {
			throw new IllegalStateException("no template " + template);
		}
		Template compiled = COMPILER.compile(new InputStreamReader(stream, StandardCharsets.UTF_8));
		return compiled.execute(model);
	}

	private static UsageController controller(UsageReader reader) {
		return controller(reader, true);
	}

	private static UsageController controller(UsageReader reader, boolean recentRequests) {
		UsageView view = new UsageView(reader,
				new UsageProperties(null, "sluice_llm_usage_daily", "sluice_llm_usage", recentRequests, true),
				new ClusterStatus());
		return new UsageController(view,
				new UsageProperties(null, "sluice_llm_usage_daily", "sluice_llm_usage", recentRequests, true),
				new ClusterStatus(),
				new AudienceResolver(new AudienceProperties("preferred_username", ".llm.example.com")));
	}

	private static TestingAuthenticationToken authentication() {
		return new TestingAuthenticationToken("making", "n/a");
	}

	private static MockHttpServletRequest request(String query) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/usage");
		request.setQueryString(query);
		return request;
	}

	private static ExtendedModelMap model() {
		ExtendedModelMap model = new ExtendedModelMap();
		model.put("src", (Mustache.Lambda) (fragment, out) -> out.write(fragment.execute()));
		return model;
	}

	@Test
	void theOverviewIsTheAudienceRouteEvenWhenTheRequestNamesAnother() {
		StubReader reader = new StubReader(ROWS, OUTCOMES, List.of());
		UsageController controller = controller(reader);
		ExtendedModelMap model = model();
		// an external route parameter is accepted by nothing: the mapping has no such
		// parameter, and the query only ever carries the audience
		String template = controller.overview("7d", null, null, "daily", "24", null, authentication(),
				request("range=7d&route=someone-else.llm.example.com"), model);

		assertThat(reader.dailyRoutes).containsExactly(AUDIENCE);
		assertThat(template).isEqualTo("usage/overview");
		String html = render(template, model);
		assertThat(html).contains("Usage for <span class=\"mono\">making.llm.example.com</span>");
		assertThat(html).contains("1,110"); // tokens
		assertThat(html).contains("15"); // requests
		assertThat(html).contains("Cache read").contains("Cache creation");
		assertThat(html).contains("m1").contains("m2");
		assertThat(html).contains("<svg").contains("Top models by tokens").contains("Outcomes");
		assertThat(html).contains("APIs by requests").contains("anthropic").contains("openai");
		assertThat(html).contains("href=\"/usage/models?model&#x3D;m1&amp;range&#x3D;7d\"");
		assertThat(html).contains("href=\"/usage/requests?range&#x3D;7d\""); // recent
																				// requests
																				// on
		assertThat(html).contains("class=\"refresh\" href=\"/usage?range&#x3D;7d");
		// the token legend narrows the chart to its kind in place
		assertThat(html).contains("href=\"/usage?range=7d&amp;tokens=input\"");
		assertThat(html).contains("hx-target=\"#token-trend\" hx-select=\"#token-trend\"");
	}

	@Test
	void theModelsListAndAModelsPageKeepTheRoute() {
		StubReader reader = new StubReader(ROWS, OUTCOMES, List.of());
		UsageController controller = controller(reader);
		ExtendedModelMap model = model();
		String template = controller.models("7d", null, null, "m1", "daily", "24", null, authentication(),
				request("range=7d&model=m1&route=someone-else"), model);

		assertThat(reader.dailyRoutes).containsExactly(AUDIENCE);
		assertThat(template).isEqualTo("usage/model");
		String html = render(template, model);
		assertThat(html).contains("<h1 class=\"page-title\">m1</h1>");
		assertThat(html).contains("66.7%"); // 10 of 15 requests
		assertThat(html).contains("chart-legend");
	}

	@Test
	void theHourlyViewShowsRequestsTokensIssuesAndLatency() {
		// the controller's window ends now, so the rows name the current epoch hour
		HourlyWindow window = HourlyWindow.parse("6", Instant.now());
		List<HourlyRow> rows = List.of(
				new HourlyRow(window.toHour(), "complete", "anthropic", 5, 10, 20, 30, 40, 4_500, 2_000),
				new HourlyRow(window.toHour(), "cut", "openai", 1, 0, 0, 0, 0, 599_919, 599_919));
		StubReader reader = new StubReader(ROWS, OUTCOMES, rows);
		UsageController controller = controller(reader);
		ExtendedModelMap model = model();
		String template = controller.overview("7d", null, null, "hourly", "6", null, authentication(),
				request("mode=hourly&hours=6&route=someone-else"), model);

		assertThat(reader.hourlyRoutes).containsExactly(AUDIENCE);
		assertThat(template).isEqualTo("usage/hourly");
		String html = render(template, model);
		assertThat(html).contains("Last 6 hours").contains("Issues").contains("cut");
		assertThat(html).contains("latency-trend").contains("latency-distribution");
		assertThat(html).contains("Mean latency").contains("p95 latency").contains("p50 1.5 s");
		assertThat(html).contains("href=\"/usage?mode=hourly&amp;hours=6&amp;tokens=input\"");
		assertThat(html).doesNotContain("name=\"from\"");
	}

	@Test
	void anEmptyRangeSaysSoWithoutCharts() {
		UsageController controller = controller(new StubReader(List.of(), List.of(), List.of()));
		ExtendedModelMap model = model();
		String template = controller.overview("7d", null, null, "daily", "24", null, authentication(),
				request("range=7d"), model);
		String html = render(template, model);

		assertThat(html).contains("No requests in this range.");
		assertThat(html).doesNotContain("<svg").doesNotContain("Top models by tokens");
	}

	@Test
	void anUnreachableClusterIsItsOwnStateWithTheNavigationIntact() {
		UsageController controller = controller(
				new StubReader(List.of(), List.of(), List.of(), new GemfireException("no servers: nothing answered")));
		ExtendedModelMap model = model();
		String template = controller.overview("7d", null, null, "daily", "24", null, authentication(),
				request("range=7d"), model);
		String html = render(template, model);

		assertThat(html).contains("The cluster is unreachable.");
		assertThat(html).contains("no servers: nothing answered");
		assertThat(html).contains("href=\"/usage/models?range&#x3D;7d\"");
		assertThat(html).doesNotContain("<svg");
	}

	@Test
	void theRecentViewIsOffUnlessEnabledAndShowsTheNewestWhenOn() {
		UsageController off = controller(new StubReader(ROWS, OUTCOMES, List.of()), false);
		ExtendedModelMap offModel = model();
		String offHtml = render(
				off.requests("7d", null, null, null, null, authentication(), request("range=7d"), offModel), offModel);
		assertThat(offHtml).contains("The recent-requests view is off");

		RequestRow request = new RequestRow(1796207951476L, AUDIENCE, "anthropic", "m1", "complete", 200, 1234, 5, 6, 7,
				8, "/v1/messages");
		StubReader reader = new StubReader(ROWS, OUTCOMES, List.of());
		reader.recent = List.of(request);
		UsageController on = controller(reader);
		ExtendedModelMap onModel = model();
		String onHtml = render(
				on.requests("7d", null, null, null, null, authentication(), request("range=7d"), onModel), onModel);
		assertThat(reader.recentRoutes).containsExactly(AUDIENCE);
		assertThat(onHtml).contains("/v1/messages").contains("complete").contains("1.2 s");
		assertThat(onHtml).contains("name=\"model\"").contains("name=\"outcome\"").doesNotContain("name=\"route\"");
	}

	/** A reader that answers from memory and records the route of every query. */
	private static final class StubReader implements UsageReader {

		final List<String> dailyRoutes = new ArrayList<>();

		final List<String> hourlyRoutes = new ArrayList<>();

		final List<String> recentRoutes = new ArrayList<>();

		private final List<DailyRow> rows;

		private final List<OutcomeRow> outcomes;

		private final List<HourlyRow> hourly;

		private final @Nullable GemfireException failure;

		List<RequestRow> recent = List.of();

		StubReader(List<DailyRow> rows, List<OutcomeRow> outcomes, List<HourlyRow> hourly) {
			this(rows, outcomes, hourly, null);
		}

		StubReader(List<DailyRow> rows, List<OutcomeRow> outcomes, List<HourlyRow> hourly,
				@Nullable GemfireException failure) {
			this.rows = rows;
			this.outcomes = outcomes;
			this.hourly = hourly;
			this.failure = failure;
		}

		@Override
		public List<DailyRow> daily(UsageRange range, String route) throws GemfireException {
			fail();
			this.dailyRoutes.add(route);
			return this.rows;
		}

		@Override
		public List<RequestRow> recent(UsageRange range, String route, @Nullable String model, @Nullable String outcome)
				throws GemfireException {
			fail();
			this.recentRoutes.add(route);
			return this.recent;
		}

		@Override
		public List<OutcomeRow> outcomes(UsageRange range, String route, @Nullable String model,
				@Nullable String client) {
			return this.outcomes;
		}

		@Override
		public List<HourlyRow> hourly(HourlyWindow window, String route, @Nullable String model,
				@Nullable String client) throws GemfireException {
			fail();
			this.hourlyRoutes.add(route);
			return this.hourly;
		}

		@Override
		public List<HourlyDimensionRow> hourlyBy(HourlyWindow window, Dimension dimension, String route) {
			return List.of();
		}

		@Override
		public List<LatencyRow> latency(HourlyWindow window, String route, @Nullable String model,
				@Nullable String client) throws GemfireException {
			fail();
			return List.of(new LatencyRow(1, 3, 4_500, 2_400), new LatencyRow(2, 3, 7_500, 2_999));
		}

		private void fail() throws GemfireException {
			if (this.failure != null) {
				throw this.failure;
			}
		}

	}

}
