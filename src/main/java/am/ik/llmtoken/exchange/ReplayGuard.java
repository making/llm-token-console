package am.ik.llmtoken.exchange;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Component;

/**
 * Remembers the {@code jti} of exchanged external tokens until they expire, so that a
 * token cannot be exchanged twice.
 */
@Component
public class ReplayGuard {

	private static final Duration CLOCK_SKEW = Duration.ofSeconds(60);

	private static final int PURGE_THRESHOLD = 10_000;

	private final ConcurrentHashMap<String, Instant> seen = new ConcurrentHashMap<>();

	private final InstantSource instantSource;

	public ReplayGuard(InstantSource instantSource) {
		this.instantSource = instantSource;
	}

	/**
	 * Register the token ID.
	 * @param issuer the external issuer
	 * @param jti the external token ID
	 * @param expiresAt the external token's expiry
	 * @return true when the ID was not seen before, false when it is a replay
	 */
	public boolean register(String issuer, String jti, Instant expiresAt) {
		if (this.seen.size() > PURGE_THRESHOLD) {
			purge();
		}
		String key = issuer + "|" + jti;
		Instant expiry = expiresAt.plus(CLOCK_SKEW);
		AtomicBoolean fresh = new AtomicBoolean();
		this.seen.compute(key, (ignored, existing) -> {
			if (existing != null && existing.isAfter(this.instantSource.instant())) {
				return existing;
			}
			fresh.set(true);
			return expiry;
		});
		return fresh.get();
	}

	private void purge() {
		Instant now = this.instantSource.instant();
		this.seen.entrySet().removeIf(entry -> entry.getValue().isBefore(now));
	}

}
