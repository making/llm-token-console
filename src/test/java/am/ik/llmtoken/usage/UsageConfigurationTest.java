package am.ik.llmtoken.usage;

import java.time.Duration;
import java.util.List;

import am.ik.llmtoken.gemfire.GemfireException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Without a cluster the application still starts: the reader is the one that fails every
 * query with the reason, which each page renders as its unreachable state.
 */
class UsageConfigurationTest {

	private static UsageProperties properties(UsageProperties.@org.jspecify.annotations.Nullable Gemfire gemfire) {
		return new UsageProperties(gemfire, "sluice_llm_usage_daily", "sluice_llm_usage", true, true);
	}

	@Test
	void noSettingsIsAnUnconfiguredReaderThatSaysWhy() {
		UsageReader reader = new UsageConfiguration().usageReader(properties(null));
		assertThat(reader).isInstanceOf(UnconfiguredUsageReader.class);
		assertThatThrownBy(() -> reader.daily(UsageRange.defaultRange(java.time.LocalDate.of(2026, 12, 2)), "r"))
			.isInstanceOf(GemfireException.class)
			.hasMessageContaining("not configured");
	}

	@Test
	void emptyAddressesAreNoSettingsEither() {
		UsageProperties.Gemfire gemfire = new UsageProperties.Gemfire(List.of(), List.of(), null, null, null, null,
				null, Duration.ofSeconds(5));
		assertThat(new UsageConfiguration().usageReader(properties(gemfire)))
			.isInstanceOf(UnconfiguredUsageReader.class);
	}

}
