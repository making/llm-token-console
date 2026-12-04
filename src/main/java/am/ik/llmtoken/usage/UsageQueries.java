package am.ik.llmtoken.usage;

import java.util.ArrayList;
import java.util.List;

import am.ik.llmtoken.gemfire.v1.proto.Value;
import org.jspecify.annotations.Nullable;

/**
 * The OQL the console runs. The route is not a filter a request may leave out: every
 * query pins it, so a page can only ever read the logged-in user's own usage. Every user
 * value is a positional {@code Value}; only the region name (configuration), the fixed
 * filter fragments and the grouping field of a fixed {@link Dimension} are interpolated.
 */
public final class UsageQueries {

	private UsageQueries() {
	}

	/**
	 * One aggregate query serves every daily view: the sums of every day, API, model and
	 * client of the route in the range; the views group them in Java.
	 */
	static String daily(String region) {
		return "SELECT d.day AS day, d.route AS route, d.api AS api, d.model AS model, "
				+ "d.client_id AS client, SUM(d.requests) AS requests, SUM(d.errors) AS errors, "
				+ "SUM(d.input_tokens) AS input, SUM(d.output_tokens) AS output, "
				+ "SUM(d.cache_read_tokens) AS cache_read, SUM(d.cache_creation_tokens) AS cache_creation " + "FROM /"
				+ region + " d WHERE d.day >= $1 AND d.day <= $2 AND d.route = $3 "
				+ "GROUP BY d.day, d.route, d.api, d.model, d.client_id";
	}

	/**
	 * The route's recent detail records, newest first; one past the page shows there are
	 * more.
	 */
	static String recent(String region, boolean model, boolean outcome) {
		StringBuilder oql = new StringBuilder("SELECT r.started_at AS started_at, r.route AS route, ")
			.append("r.api AS api, r.model AS model, r.outcome AS outcome, r.status AS status, ")
			.append("r.duration_ms AS duration_ms, r.input_tokens AS input, r.output_tokens AS output, ")
			.append("r.cache_read_tokens AS cache_read, r.cache_creation_tokens AS cache_creation, ")
			.append("r.path AS path FROM /")
			.append(region)
			.append(" r WHERE r.started_at >= $1 AND r.started_at < $2 AND r.route = $3");
		int parameter = 4;
		if (model) {
			oql.append(" AND r.model = $").append(parameter++);
		}
		if (outcome) {
			oql.append(" AND r.outcome = $").append(parameter++);
		}
		return oql.append(" ORDER BY r.started_at DESC LIMIT ").append(GemfireUsageReader.PAGE_SIZE + 1).toString();
	}

	/**
	 * The route's outcomes in the range, from the detail region, optionally narrowed to a
	 * model or client. The window is the range's UTC days.
	 */
	static String outcomes(String region, boolean model, boolean client) {
		StringBuilder oql = new StringBuilder("SELECT r.outcome AS outcome, COUNT(*) AS requests, ")
			.append("SUM(r.input_tokens) AS input, SUM(r.output_tokens) AS output, ")
			.append("SUM(r.cache_read_tokens) AS cache_read, SUM(r.cache_creation_tokens) AS cache_creation, ")
			.append("SUM(r.duration_ms) AS duration_ms, MAX(r.duration_ms) AS max_duration_ms ")
			.append("FROM /")
			.append(region)
			.append(" r WHERE r.started_at >= $1 AND r.started_at < $2 AND r.route = $3");
		int parameter = 4;
		if (model) {
			oql.append(" AND r.model = $").append(parameter++);
		}
		if (client) {
			oql.append(" AND r.client_id = $").append(parameter++);
		}
		return oql.append(" GROUP BY r.outcome").toString();
	}

	/**
	 * The route's hours and outcomes in the window, from the detail region, optionally
	 * narrowed to a model or client.
	 */
	static String hourly(String region, boolean model, boolean client) {
		StringBuilder oql = new StringBuilder("SELECT r.started_at / 3600000 AS hour, r.outcome AS outcome, ")
			.append("r.api AS api, COUNT(*) AS requests, SUM(r.input_tokens) AS input, ")
			.append("SUM(r.output_tokens) AS output, ")
			.append("SUM(r.cache_read_tokens) AS cache_read, SUM(r.cache_creation_tokens) AS cache_creation, ")
			.append("SUM(r.duration_ms) AS duration_ms, MAX(r.duration_ms) AS max_duration_ms ")
			.append("FROM /")
			.append(region)
			.append(" r WHERE r.started_at >= $1 AND r.started_at < $2 AND r.route = $3");
		int parameter = 4;
		if (model) {
			oql.append(" AND r.model = $").append(parameter++);
		}
		if (client) {
			oql.append(" AND r.client_id = $").append(parameter++);
		}
		return oql.append(" GROUP BY r.started_at / 3600000, r.outcome, r.api").toString();
	}

	/**
	 * The route's hours and outcomes per model or client for an hourly list; the grouped
	 * field comes from {@link Dimension}, never from a request.
	 */
	static String hourlyBy(String region, Dimension dimension) {
		return "SELECT r." + dimension.field() + " AS name, r.outcome AS outcome, "
				+ "r.started_at / 3600000 AS hour, COUNT(*) AS requests, SUM(r.input_tokens) AS input, "
				+ "SUM(r.output_tokens) AS output, SUM(r.cache_read_tokens) AS cache_read, "
				+ "SUM(r.cache_creation_tokens) AS cache_creation, SUM(r.duration_ms) AS duration_ms FROM /" + region
				+ " r WHERE r.started_at >= $1 AND r.started_at < $2 AND r.route = $3 GROUP BY r." + dimension.field()
				+ ", r.outcome, r.started_at / 3600000";
	}

	/**
	 * The route's durations in one-second buckets, from the detail region, optionally
	 * narrowed to a model or client. The rows feed the latency distribution: the counts
	 * give the percentiles, the sums the mean, the maxima the slowest.
	 */
	static String latency(String region, boolean model, boolean client) {
		StringBuilder oql = new StringBuilder("SELECT r.duration_ms / 1000 AS bucket_s, COUNT(*) AS requests, ")
			.append("SUM(r.duration_ms) AS duration_ms, MAX(r.duration_ms) AS max_duration_ms ")
			.append("FROM /")
			.append(region)
			.append(" r WHERE r.started_at >= $1 AND r.started_at < $2 AND r.route = $3");
		int parameter = 4;
		if (model) {
			oql.append(" AND r.model = $").append(parameter++);
		}
		if (client) {
			oql.append(" AND r.client_id = $").append(parameter++);
		}
		return oql.append(" GROUP BY r.duration_ms / 1000").toString();
	}

	static List<Value> dailyParameters(UsageRange range, String route) {
		List<Value> parameters = new ArrayList<>();
		parameters.add(string(range.fromValue()));
		parameters.add(string(range.toValue()));
		parameters.add(string(route));
		return parameters;
	}

	static List<Value> hourlyParameters(HourlyWindow window, String route) {
		return List.of(Value.newBuilder().setInt64(window.start().toEpochMilli()).build(),
				Value.newBuilder().setInt64(window.end().toEpochMilli()).build(), string(route));
	}

	static List<Value> hourlyParameters(HourlyWindow window, String route, @Nullable String model,
			@Nullable String client) {
		List<Value> parameters = new ArrayList<>();
		parameters.add(Value.newBuilder().setInt64(window.start().toEpochMilli()).build());
		parameters.add(Value.newBuilder().setInt64(window.end().toEpochMilli()).build());
		parameters.add(string(route));
		for (String filter : new String[] { model, client }) {
			if (present(filter)) {
				parameters.add(string(filter));
			}
		}
		return parameters;
	}

	static List<Value> outcomeParameters(UsageRange range, String route, @Nullable String model,
			@Nullable String client) {
		List<Value> parameters = new ArrayList<>();
		parameters.add(Value.newBuilder().setInt64(range.startMillis()).build());
		parameters.add(Value.newBuilder().setInt64(range.endMillisExclusive()).build());
		parameters.add(string(route));
		for (String filter : new String[] { model, client }) {
			if (present(filter)) {
				parameters.add(string(filter));
			}
		}
		return parameters;
	}

	static List<Value> recentParameters(UsageRange range, String route, @Nullable String model,
			@Nullable String outcome) {
		List<Value> parameters = new ArrayList<>();
		parameters.add(Value.newBuilder().setInt64(range.startMillis()).build());
		parameters.add(Value.newBuilder().setInt64(range.endMillisExclusive()).build());
		parameters.add(string(route));
		for (String filter : new String[] { model, outcome }) {
			if (present(filter)) {
				parameters.add(string(filter));
			}
		}
		return parameters;
	}

	private static boolean present(@Nullable String value) {
		return value != null && !value.isBlank();
	}

	private static Value string(String value) {
		return Value.newBuilder().setString(value).build();
	}

}
