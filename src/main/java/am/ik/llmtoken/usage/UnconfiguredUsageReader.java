package am.ik.llmtoken.usage;

import java.util.List;

import am.ik.llmtoken.gemfire.GemfireException;
import org.jspecify.annotations.Nullable;

/**
 * The reader of an application without a usage cluster: every view fails the same way, so
 * each page renders its unreachable state with the reason instead of the startup failing
 * or a page returning 500.
 */
final class UnconfiguredUsageReader implements UsageReader {

	private static final String REASON = "The usage cluster is not configured. Set "
			+ "llm-token.usage.gemfire.locators (or .servers) and the TLS material.";

	@Override
	public List<DailyRow> daily(UsageRange range, String route) throws GemfireException {
		throw new GemfireException(REASON);
	}

	@Override
	public List<RequestRow> recent(UsageRange range, String route, @Nullable String model, @Nullable String outcome)
			throws GemfireException {
		throw new GemfireException(REASON);
	}

	@Override
	public List<OutcomeRow> outcomes(UsageRange range, String route, @Nullable String model, @Nullable String client)
			throws GemfireException {
		throw new GemfireException(REASON);
	}

	@Override
	public List<HourlyRow> hourly(HourlyWindow window, String route, @Nullable String model, @Nullable String client)
			throws GemfireException {
		throw new GemfireException(REASON);
	}

	@Override
	public List<HourlyDimensionRow> hourlyBy(HourlyWindow window, Dimension dimension, String route)
			throws GemfireException {
		throw new GemfireException(REASON);
	}

	@Override
	public List<LatencyRow> latency(HourlyWindow window, String route, @Nullable String model, @Nullable String client)
			throws GemfireException {
		throw new GemfireException(REASON);
	}

}
