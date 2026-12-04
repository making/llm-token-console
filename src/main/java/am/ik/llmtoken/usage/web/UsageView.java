package am.ik.llmtoken.usage.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import am.ik.llmtoken.gemfire.GemfireException;
import am.ik.llmtoken.usage.ApiRow;
import am.ik.llmtoken.usage.DailyRow;
import am.ik.llmtoken.usage.Dimension;
import am.ik.llmtoken.usage.GemfireUsageReader;
import am.ik.llmtoken.usage.HourlyAggregates;
import am.ik.llmtoken.usage.HourlyDimensionRow;
import am.ik.llmtoken.usage.HourlyLists;
import am.ik.llmtoken.usage.HourlyRow;
import am.ik.llmtoken.usage.HourlyWindow;
import am.ik.llmtoken.usage.LatencyDistribution;
import am.ik.llmtoken.usage.LatencyRow;
import am.ik.llmtoken.usage.Numbers;
import am.ik.llmtoken.usage.OutcomeRow;
import am.ik.llmtoken.usage.RequestRow;
import am.ik.llmtoken.usage.UsageAggregates;
import am.ik.llmtoken.usage.UsageAggregates.Bucket;
import am.ik.llmtoken.usage.UsageAggregates.Totals;
import am.ik.llmtoken.usage.UsageProperties;
import am.ik.llmtoken.usage.UsageRange;
import am.ik.llmtoken.usage.UsageReader;
import org.jspecify.annotations.Nullable;

import org.springframework.stereotype.Component;

/**
 * Assembles each page's view model: every value is display text or a ready decision, so
 * the templates stay logic-less. A failed query becomes the page's unreachable state,
 * never an exception. Every page is built for exactly one route, the logged-in user's
 * audience.
 */
@Component
public class UsageView {

	private static final DateTimeFormatter LOCAL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

	private static final int TOP = 5;

	private final UsageReader reader;

	private final UsageProperties properties;

	private final ClusterStatus status;

	public UsageView(UsageReader reader, UsageProperties properties, ClusterStatus status) {
		this.reader = reader;
		this.properties = properties;
		this.status = status;
	}

	public record RangeOption(String id, String label, String href, boolean selected) {
	}

	public record Range(String action, String preset, String from, String to, String label, String query,
			List<RangeOption> options) {
	}

	public record TotalsView(String requests, String errors, String errorRate, String input, String output,
			String cacheRead, String cacheCreation, String tokens) {
	}

	/**
	 * One table row. {@code latency} and {@code throughput} are filled for the hourly
	 * lists only (the daily aggregates carry no duration): the mean duration and the
	 * output tokens a second of wall time.
	 */
	public record BucketView(String name, String href, String requests, String errors, String errorRate, String input,
			String output, String cacheRead, String cacheCreation, String tokens, String share, String lastDay,
			String latency, String throughput) {
	}

	/** One outcome's row, beside the bars: its requests, mean duration and slowest. */
	public record OutcomeView(String outcome, String requests, String share, String mean, String slowest) {
	}

	public record Overview(Range range, TotalsView totals, String chart, String tokenChart, String outcomeChart,
			String apiChart, @Nullable String outcomeError, List<OutcomeView> outcomeRows, String modelBars,
			List<BucketView> models, @Nullable String error, boolean empty) {
	}

	public record Models(@Nullable Range range, List<BucketView> models, @Nullable String error, boolean empty) {
	}

	public record Model(Range range, String model, TotalsView totals, String share, String chart, String tokenChart,
			String outcomeChart, String apiChart, @Nullable String outcomeError, List<OutcomeView> outcomeRows,
			List<BucketView> apis, @Nullable String error, boolean empty) {
	}

	public record Request(String time, String api, String model, String outcome, String status, String duration,
			String input, String output, String cacheRead, String cacheCreation, String path) {
	}

	public record HourlyWindowView(String label, String hours, String query) {
	}

	public record WindowOption(String id, String label, String href, boolean selected) {
	}

	public record HourlyTotalsView(String requests, String errors, String errorRate, String input, String output,
			String cacheRead, String cacheCreation, String tokens, String meanLatency, String p95Latency) {
	}

	public record Hourly(HourlyWindowView window, HourlyTotalsView totals, String requestsChart, String tokenChart,
			String latencyChart, String latencyDistribution, @Nullable String latencyError, String outcomeChart,
			String apiChart, @Nullable String outcomeError, List<OutcomeView> outcomeRows, @Nullable String error,
			boolean empty) {
	}

	public record Requests(Range range, List<Request> requests, String model, String outcome, boolean more,
			boolean enabled, @Nullable String error, boolean empty) {
	}

	public Overview overview(UsageRange range, String route, String path, @Nullable TokenKind token) {
		Range rangeView = rangeView(range, path);
		try {
			List<DailyRow> rows = daily(range, route);
			Totals totals = UsageAggregates.totals(rows);
			Map<String, Totals> models = UsageAggregates.by(rows, DailyRow::model);
			OutcomeResult outcome = outcomes(range, route, null);
			return new Overview(rangeView, totals(totals), chart(rows, range),
					tokenChart(rows, range, token, path + "?" + range.query()), outcome.chart(),
					apiBars(UsageAggregates.byApi(rows)), outcome.error(), outcome.rows(),
					bars("Top models by tokens", UsageAggregates.rankedByTokens(models, TOP), totals.tokens()),
					buckets(models, "/usage/models", "model", range, totals, TOP), null, totals.requests() == 0);
		}
		catch (GemfireException e) {
			return new Overview(rangeView, totals(Totals.ZERO), "", "", "", "", null, List.of(), "", List.of(),
					e.getMessage(), true);
		}
	}

	public Models models(UsageRange range, String route, String path) {
		Range rangeView = rangeView(range, path);
		try {
			List<DailyRow> rows = daily(range, route);
			Totals totals = UsageAggregates.totals(rows);
			return new Models(rangeView, buckets(UsageAggregates.by(rows, DailyRow::model), "/usage/models", "model",
					range, totals, Integer.MAX_VALUE), null, rows.isEmpty());
		}
		catch (GemfireException e) {
			return new Models(rangeView, List.of(), e.getMessage(), true);
		}
	}

	public Model model(UsageRange range, String route, String path, String model, @Nullable TokenKind token) {
		Range rangeView = rangeView(range, path);
		try {
			List<DailyRow> rows = daily(range, route);
			List<DailyRow> mine = UsageAggregates.where(rows, row -> row.model().equals(model));
			Totals totals = UsageAggregates.totals(mine);
			Totals all = UsageAggregates.totals(rows);
			OutcomeResult outcome = outcomes(range, route, model);
			return new Model(rangeView, model, totals(totals), Numbers.share(totals.requests(), all.requests()),
					chart(mine, range),
					tokenChart(mine, range, token, path + "?model=" + encode(model) + "&" + range.query()),
					outcome.chart(), apiBars(UsageAggregates.byApi(mine)), outcome.error(), outcome.rows(),
					buckets(UsageAggregates.by(mine, DailyRow::api), "", "api", range, totals, Integer.MAX_VALUE), null,
					mine.isEmpty());
		}
		catch (GemfireException e) {
			return new Model(rangeView, model, totals(Totals.ZERO), "0%", "", "", "", "", null, List.of(), List.of(),
					e.getMessage(), true);
		}
	}

	public Requests requests(UsageRange range, String route, String path, @Nullable String model,
			@Nullable String outcome) {
		Range rangeView = rangeView(range, path);
		String modelFilter = clean(model);
		String outcomeFilter = clean(outcome);
		if (!this.properties.recentRequests()) {
			return new Requests(rangeView, List.of(), orEmpty(modelFilter), orEmpty(outcomeFilter), false, false, null,
					true);
		}
		try {
			List<RequestRow> rows = recent(range, route, modelFilter, outcomeFilter);
			boolean more = rows.size() > GemfireUsageReader.PAGE_SIZE;
			List<Request> requests = new ArrayList<>();
			for (RequestRow row : rows.stream().limit(GemfireUsageReader.PAGE_SIZE).toList()) {
				requests.add(new Request(localTime(row.startedAt()), row.api(), row.model(), row.outcome(),
						Integer.toString(row.status()), Numbers.duration(row.durationMs()),
						Numbers.count(row.inputTokens()), Numbers.count(row.outputTokens()),
						Numbers.count(row.cacheReadTokens()), Numbers.count(row.cacheCreationTokens()), row.path()));
			}
			return new Requests(rangeView, requests, orEmpty(modelFilter), orEmpty(outcomeFilter), more, true, null,
					requests.isEmpty());
		}
		catch (GemfireException e) {
			return new Requests(rangeView, List.of(), orEmpty(modelFilter), orEmpty(outcomeFilter), false, true,
					e.getMessage(), true);
		}
	}

	public Hourly hourly(HourlyWindow window, String route, @Nullable String model, String path,
			@Nullable TokenKind token) {
		String modelFilter = clean(model);
		HourlyWindowView windowView = new HourlyWindowView(window.label(), window.hoursValue(), window.query());
		try {
			List<HourlyRow> rows = readHourly(window, route, modelFilter);
			HourlyAggregates.Totals totals = HourlyAggregates.totals(rows);
			List<HourlyAggregates.Hour> hours = HourlyAggregates.hours(rows, window);
			List<OutcomeRow> outcomes = this.properties.outcomes() ? HourlyAggregates.outcomes(rows) : List.of();
			String outcomeError = this.properties.outcomes() ? null
					: "The outcome breakdown is off (llm-token.usage.outcomes=false).";
			LatencyDistribution.Distribution distribution = null;
			String latencyError = null;
			if (this.properties.outcomes()) {
				try {
					distribution = LatencyDistribution.of(readLatency(window, route, modelFilter));
				}
				catch (GemfireException e) {
					latencyError = "The latency distribution is unavailable: " + e.getMessage();
				}
			}
			String chartName = modelFilter != null ? modelFilter : "Requests";
			String latencyName = "Requests".equals(chartName) ? "Latency" : chartName + " latency";
			String baseQuery = path + "?mode=hourly&hours=" + window.hoursValue()
					+ (modelFilter != null ? "&model=" + encode(modelFilter) : "");
			return new Hourly(windowView, hourlyTotals(totals, distribution),
					HourlyChart.requests(window, hours, chartName), HourlyChart.tokens(window, hours, token, baseQuery),
					LatencyChart.trace(window, hours, latencyName),
					distribution == null ? "" : LatencyChart.distribution(window, distribution, latencyName),
					latencyError, this.properties.outcomes() ? outcomeBars(outcomes) : "",
					apiBars(HourlyAggregates.byApi(rows)), outcomeError, outcomeRows(outcomes), null, rows.isEmpty());
		}
		catch (GemfireException e) {
			return new Hourly(windowView, hourlyTotals(HourlyAggregates.Totals.ZERO, null), "", "", "", "", null, "",
					"",
					this.properties.outcomes() ? null
							: "The outcome breakdown is off (llm-token.usage.outcomes=false).",
					List.of(), e.getMessage(), true);
		}
	}

	/** The hourly model list is the daily one over a recent window, tables and all. */
	public Models hourlyModels(HourlyWindow window, String route) {
		try {
			List<HourlyDimensionRow> rows = readHourlyBy(window, Dimension.MODEL, route);
			return new Models(null, hourlyBuckets(rows, Dimension.MODEL, window), null, rows.isEmpty());
		}
		catch (GemfireException e) {
			return new Models(null, List.of(), e.getMessage(), true);
		}
	}

	private static List<BucketView> hourlyBuckets(List<HourlyDimensionRow> rows, Dimension dimension,
			HourlyWindow window) {
		HourlyAggregates.Totals totals = HourlyLists.totals(rows);
		List<BucketView> buckets = new ArrayList<>();
		for (HourlyLists.NameBucket bucket : HourlyLists.list(rows)) {
			String href = "/usage/" + dimension.path() + "?" + dimension.parameter() + "=" + encode(bucket.name())
					+ "&mode=hourly&hours=" + window.hoursValue();
			buckets.add(new BucketView(display(bucket.name()), href, Numbers.count(bucket.requests()),
					Numbers.count(bucket.errors()), Numbers.percent(bucket.errors(), bucket.requests()),
					Numbers.count(bucket.inputTokens()), Numbers.count(bucket.outputTokens()),
					Numbers.count(bucket.cacheReadTokens()), Numbers.count(bucket.cacheCreationTokens()),
					Numbers.count(bucket.tokens()), Numbers.share(bucket.requests(), totals.requests()),
					lastHour(bucket.lastHour()), Numbers.duration(bucket.meanDurationMs()),
					Numbers.rate(bucket.outputTokensPerSecond()) + "/s"));
		}
		return buckets;
	}

	private List<HourlyDimensionRow> readHourlyBy(HourlyWindow window, Dimension dimension, String route)
			throws GemfireException {
		try {
			List<HourlyDimensionRow> rows = this.reader.hourlyBy(window, dimension, route);
			this.status.up();
			return rows;
		}
		catch (GemfireException e) {
			this.status.down(e.getMessage());
			throw e;
		}
	}

	private static String lastHour(long epochHour) {
		return DateTimeFormatter.ofPattern("MM-dd HH", Locale.ROOT)
			.format(Instant.ofEpochSecond(epochHour * 3600L).atZone(ZoneId.systemDefault()));
	}

	private static HourlyTotalsView hourlyTotals(HourlyAggregates.Totals totals,
			LatencyDistribution.@Nullable Distribution distribution) {
		return new HourlyTotalsView(Numbers.count(totals.requests()), Numbers.count(totals.errors()),
				Numbers.percent(totals.errors(), totals.requests()), Numbers.count(totals.inputTokens()),
				Numbers.count(totals.outputTokens()), Numbers.count(totals.cacheReadTokens()),
				Numbers.count(totals.cacheCreationTokens()), Numbers.count(totals.tokens()),
				distribution == null ? "" : Numbers.duration(distribution.meanMs()),
				distribution == null ? "" : Numbers.duration(distribution.p95Ms()));
	}

	private List<LatencyRow> readLatency(HourlyWindow window, String route, @Nullable String model)
			throws GemfireException {
		try {
			List<LatencyRow> rows = this.reader.latency(window, route, model, null);
			this.status.up();
			return rows;
		}
		catch (GemfireException e) {
			this.status.down(e.getMessage());
			throw e;
		}
	}

	private List<HourlyRow> readHourly(HourlyWindow window, String route, @Nullable String model)
			throws GemfireException {
		try {
			List<HourlyRow> rows = this.reader.hourly(window, route, model, null);
			this.status.up();
			return rows;
		}
		catch (GemfireException e) {
			this.status.down(e.getMessage());
			throw e;
		}
	}

	private Range rangeView(UsageRange range, String path) {
		List<RangeOption> options = new ArrayList<>();
		for (UsageRange.Preset preset : List.of(UsageRange.Preset.TODAY, UsageRange.Preset.SEVEN_DAYS,
				UsageRange.Preset.THIRTY_DAYS)) {
			options.add(new RangeOption(preset.id(), preset.label(), path + "?range=" + preset.id(),
					range.preset() == preset));
		}
		options.add(new RangeOption(UsageRange.Preset.CUSTOM.id(), UsageRange.Preset.CUSTOM.label(),
				path + "?range=custom&from=" + range.fromValue() + "&to=" + range.toValue(),
				range.preset() == UsageRange.Preset.CUSTOM));
		return new Range(path, range.preset().id(), range.fromValue(), range.toValue(), range.label(), range.query(),
				options);
	}

	private List<BucketView> buckets(Map<String, Totals> groups, String base, String parameter, UsageRange range,
			Totals overall, int limit) {
		List<BucketView> buckets = new ArrayList<>();
		for (Bucket bucket : UsageAggregates.ranked(groups, limit)) {
			buckets.add(bucket(bucket, base, parameter, range, overall));
		}
		return buckets;
	}

	private BucketView bucket(Bucket bucket, String base, String parameter, UsageRange range, Totals overall) {
		String href = base.isEmpty() ? "" : base + "?" + parameter + "=" + encode(bucket.name()) + "&" + range.query();
		return new BucketView(display(bucket.name()), href, Numbers.count(bucket.totals().requests()),
				Numbers.count(bucket.totals().errors()),
				Numbers.percent(bucket.totals().errors(), bucket.totals().requests()),
				Numbers.count(bucket.totals().inputTokens()), Numbers.count(bucket.totals().outputTokens()),
				Numbers.count(bucket.totals().cacheReadTokens()), Numbers.count(bucket.totals().cacheCreationTokens()),
				Numbers.count(bucket.totals().tokens()), Numbers.share(bucket.totals().requests(), overall.requests()),
				"", "", "");
	}

	private static TotalsView totals(Totals totals) {
		return new TotalsView(Numbers.count(totals.requests()), Numbers.count(totals.errors()),
				Numbers.percent(totals.errors(), totals.requests()), Numbers.count(totals.inputTokens()),
				Numbers.count(totals.outputTokens()), Numbers.count(totals.cacheReadTokens()),
				Numbers.count(totals.cacheCreationTokens()), Numbers.count(totals.tokens()));
	}

	private List<DailyRow> daily(UsageRange range, String route) throws GemfireException {
		try {
			List<DailyRow> rows = this.reader.daily(range, route);
			this.status.up();
			return rows;
		}
		catch (GemfireException e) {
			this.status.down(e.getMessage());
			throw e;
		}
	}

	private List<RequestRow> recent(UsageRange range, String route, @Nullable String model, @Nullable String outcome)
			throws GemfireException {
		try {
			List<RequestRow> rows = this.reader.recent(range, route, model, outcome);
			this.status.up();
			return rows;
		}
		catch (GemfireException e) {
			this.status.down(e.getMessage());
			throw e;
		}
	}

	private static String chart(List<DailyRow> rows, UsageRange range) {
		return StripChart.render(range, UsageAggregates.perDay(rows, range));
	}

	private static String tokenChart(List<DailyRow> rows, UsageRange range, @Nullable TokenKind token,
			String baseQuery) {
		return TokenChart.render(range, UsageAggregates.perDay(rows, range), token, baseQuery);
	}

	private static String bars(String title, List<Bucket> buckets, long overallTokens) {
		return ChartBars.render(title,
				buckets.stream()
					.map(bucket -> new ChartBars.Bar(bucket.name(), bucket.totals().tokens(),
							Numbers.share(bucket.totals().tokens(), overallTokens), "measure"))
					.toList(),
				true);
	}

	private record OutcomeResult(String chart, @Nullable String error, List<OutcomeView> rows) {
	}

	private OutcomeResult outcomes(UsageRange range, String route, @Nullable String model) {
		if (!this.properties.outcomes()) {
			return new OutcomeResult("", "The outcome breakdown is off (llm-token.usage.outcomes=false).", List.of());
		}
		try {
			List<OutcomeRow> rows = this.reader.outcomes(range, route, model, null);
			return new OutcomeResult(outcomeBars(rows), null, outcomeRows(rows));
		}
		catch (GemfireException e) {
			return new OutcomeResult("", "The outcome breakdown is unavailable: " + e.getMessage(), List.of());
		}
	}

	private static List<OutcomeView> outcomeRows(List<OutcomeRow> rows) {
		long total = rows.stream().mapToLong(OutcomeRow::requests).sum();
		return rows.stream()
			.sorted(Comparator.comparingLong(OutcomeRow::requests).reversed().thenComparing(OutcomeRow::outcome))
			.map(row -> new OutcomeView(display(row.outcome()), Numbers.count(row.requests()),
					Numbers.share(row.requests(), total), Numbers.duration(row.meanDurationMs()),
					Numbers.duration(row.maxDurationMs())))
			.toList();
	}

	private static String outcomeBars(List<OutcomeRow> rows) {
		long total = rows.stream().mapToLong(OutcomeRow::requests).sum();
		List<ChartBars.Bar> bars = rows.stream()
			.sorted(Comparator.comparingLong(OutcomeRow::requests).reversed().thenComparing(OutcomeRow::outcome))
			.map(row -> new ChartBars.Bar(display(row.outcome()), row.requests(), Numbers.share(row.requests(), total),
					tone(row.outcome())))
			.toList();
		return ChartBars.render("Outcomes by requests", bars, false);
	}

	private static String apiBars(List<ApiRow> rows) {
		long total = rows.stream().mapToLong(ApiRow::requests).sum();
		List<ChartBars.Bar> bars = rows.stream()
			.map(row -> new ChartBars.Bar(display(row.api()), row.requests(), Numbers.share(row.requests(), total),
					"measure"))
			.toList();
		return ChartBars.render("APIs by requests", bars, false);
	}

	private static String tone(String outcome) {
		if ("complete".equals(outcome)) {
			return "ok";
		}
		if ("cut".equals(outcome)) {
			return "cut";
		}
		if ("error".equals(outcome) || outcome.startsWith("status_")) {
			return "fault";
		}
		return "other";
	}

	private static String localTime(long epochMillis) {
		return LOCAL_TIME.format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()));
	}

	private static String display(String name) {
		return name == null || name.isEmpty() ? "(none)" : name;
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

	private static @Nullable String clean(@Nullable String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

	private static String orEmpty(@Nullable String value) {
		return value == null ? "" : value;
	}

	static LocalDate today() {
		return LocalDate.now(ZoneId.of("UTC"));
	}

}
