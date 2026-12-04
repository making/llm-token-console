package am.ik.llmtoken.usage;

import java.util.List;

import am.ik.llmtoken.gemfire.GemfireException;
import org.jspecify.annotations.Nullable;

/**
 * What the views read: the daily aggregates of one route, and optionally its detail
 * records. The route is a parameter of every method, never optional: the controller
 * passes the logged-in user's audience.
 */
public interface UsageReader extends AutoCloseable {

	/** The route's aggregates, one row per day, API, model and client. */
	List<DailyRow> daily(UsageRange range, String route) throws GemfireException;

	/** The route's newest detail records of the range, one page. */
	List<RequestRow> recent(UsageRange range, String route, @Nullable String model, @Nullable String outcome)
			throws GemfireException;

	/**
	 * The route's outcomes in the range, optionally narrowed to a model or client.
	 */
	List<OutcomeRow> outcomes(UsageRange range, String route, @Nullable String model, @Nullable String client)
			throws GemfireException;

	/** The route's hours and outcomes in the window, optionally narrowed. */
	List<HourlyRow> hourly(HourlyWindow window, String route, @Nullable String model, @Nullable String client)
			throws GemfireException;

	/** The route's hours and outcomes per model or client. */
	List<HourlyDimensionRow> hourlyBy(HourlyWindow window, Dimension dimension, String route) throws GemfireException;

	/** The route's durations in one-second buckets, optionally narrowed. */
	List<LatencyRow> latency(HourlyWindow window, String route, @Nullable String model, @Nullable String client)
			throws GemfireException;

	@Override
	default void close() {
	}

}
