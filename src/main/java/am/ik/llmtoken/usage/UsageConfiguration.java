package am.ik.llmtoken.usage;

import java.nio.file.Path;

import am.ik.llmtoken.gemfire.GemfireCluster;
import am.ik.llmtoken.gemfire.GemfireSettings;
import org.jspecify.annotations.Nullable;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The client of the usage cluster. Opening it waits for nothing: a cluster that is down
 * makes each view render its unreachable state. Without settings the reader fails every
 * query with that reason, so the application still starts and the other pages work.
 */
@Configuration(proxyBeanMethods = false)
class UsageConfiguration {

	@Bean(destroyMethod = "close")
	UsageReader usageReader(UsageProperties properties) {
		UsageProperties.Gemfire gemfire = properties.gemfire();
		if (gemfire == null || !gemfire.configured()) {
			return new UnconfiguredUsageReader();
		}
		GemfireSettings settings = GemfireSettings.builder()
			.label("llm-token-console")
			.servers(gemfire.servers())
			.locators(gemfire.locators())
			.tls(tls(gemfire))
			.token(gemfire.token())
			.timeout(gemfire.timeout())
			.build();
		return new GemfireUsageReader(GemfireCluster.open(settings), properties.dailyRegion(),
				properties.detailRegion());
	}

	private static GemfireSettings.@Nullable Tls tls(UsageProperties.Gemfire gemfire) {
		if (gemfire.caPem() == null && gemfire.certPem() == null && gemfire.keyPem() == null
				&& gemfire.serverName() == null) {
			return null;
		}
		return new GemfireSettings.Tls(path(gemfire.caPem()), path(gemfire.certPem()), path(gemfire.keyPem()),
				gemfire.serverName());
	}

	private static @Nullable Path path(@Nullable String value) {
		return value == null || value.isBlank() ? null : Path.of(value);
	}

}
