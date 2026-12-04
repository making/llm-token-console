package am.ik.llmtoken.usage;

import java.time.Duration;
import java.util.List;

import org.jspecify.annotations.Nullable;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the usage dashboard reaches the read-only {@code llm-usage} cluster and which
 * regions it reads.
 *
 * @param gemfire how the cluster is reached; absent or empty when the dashboard is not
 * configured, and every page says so
 * @param dailyRegion the daily aggregates' region (kept)
 * @param detailRegion the per-request records' region (expired by its TTL)
 * @param recentRequests whether the recent-requests view is served
 * @param outcomes whether the detail-region views (the outcome breakdown and the latency
 * distribution) are served
 */
@ConfigurationProperties(prefix = "llm-token.usage")
public record UsageProperties(@Nullable Gemfire gemfire, @DefaultValue("sluice_llm_usage_daily") String dailyRegion,
		@DefaultValue("sluice_llm_usage") String detailRegion, @DefaultValue("true") boolean recentRequests,
		@DefaultValue("true") boolean outcomes) {

	/**
	 * The GemFire for gRPC cluster, read-only.
	 *
	 * @param locators {@code host:port} of the locators naming the servers by xDS, tried
	 * in order; empty when the servers are given
	 * @param servers {@code host:port} of the servers, when no locator is given
	 * @param caPem the CA of their certificates (a PEM file); null for the system's roots
	 * @param certPem the client certificate (a PEM file), with {@code keyPem}: mTLS
	 * @param keyPem the client key (a PEM file)
	 * @param serverName the name verified in the certificates and sent as SNI; null for
	 * each address's host
	 * @param token sent as {@code authorization: Bearer <token>}
	 * @param timeout the bound on each call, and on a discovery's first answer
	 */
	public record Gemfire(@DefaultValue List<String> locators, @DefaultValue List<String> servers,
			@Nullable String caPem, @Nullable String certPem, @Nullable String keyPem, @Nullable String serverName,
			@Nullable String token, @DefaultValue("5s") Duration timeout) {

		public Gemfire {
			locators = addresses(locators);
			servers = addresses(servers);
			caPem = blank(caPem);
			certPem = blank(certPem);
			keyPem = blank(keyPem);
			serverName = blank(serverName);
			token = blank(token);
		}

		private static @Nullable String blank(@Nullable String value) {
			return value == null || value.isBlank() ? null : value.strip();
		}

		/** A property left empty is no address; the settings then name no cluster. */
		private static List<String> addresses(@Nullable List<String> addresses) {
			return addresses == null ? List.of()
					: addresses.stream().map(String::strip).filter(address -> !address.isEmpty()).toList();
		}

		/** Whether the settings name a cluster to reach at all. */
		public boolean configured() {
			return !this.locators.isEmpty() || !this.servers.isEmpty();
		}

	}

}
