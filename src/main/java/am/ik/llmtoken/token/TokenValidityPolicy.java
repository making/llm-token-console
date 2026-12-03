package am.ik.llmtoken.token;

import java.time.Duration;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import am.ik.llmtoken.GroupValidityProperties;
import am.ik.llmtoken.LlmTokenProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

/**
 * Derives the longest token lifetime a user may request from the groups in the OIDC
 * groups claim. The bound is the longest configured bound among the user's groups,
 * clamped to [1 hour, the global maximum]. A user in no configured group gets a bound of
 * 0, which means that no token can be issued.
 */
@Service
public class TokenValidityPolicy {

	public static final long MIN_HOURS = 1;

	private final LlmTokenProperties properties;

	private final GroupValidityProperties groupProperties;

	public TokenValidityPolicy(LlmTokenProperties properties, GroupValidityProperties groupProperties) {
		this.properties = properties;
		this.groupProperties = groupProperties;
	}

	/**
	 * The limit that applies to the authenticated user.
	 * @param authentication the authenticated user
	 * @return the applicable limit
	 */
	public ValidityLimit limitFor(Authentication authentication) {
		return limitForGroups(groupsOf(authentication));
	}

	ValidityLimit limitForGroups(Collection<String> groups) {
		long globalMax = Math.max(MIN_HOURS, this.properties.maxValidityHours());
		Map<String, Duration> mapping = this.groupProperties.maxValidity();
		long maxHours = 0;
		Set<String> limitingGroups = new LinkedHashSet<>();
		for (String group : groups) {
			Duration configured = mapping.get(group);
			if (configured == null) {
				continue;
			}
			long bound = Math.min(globalMax, Math.max(MIN_HOURS, configured.toHours()));
			if (bound > maxHours) {
				maxHours = bound;
				limitingGroups.clear();
				limitingGroups.add(group);
			}
			else if (bound == maxHours) {
				limitingGroups.add(group);
			}
		}
		return new ValidityLimit(maxHours, Set.copyOf(limitingGroups));
	}

	/**
	 * The group memberships carried by the configured OIDC claim.
	 * @param authentication the authenticated user
	 * @return the group names, empty when the claim is absent
	 */
	public Set<String> groupsOf(Authentication authentication) {
		if (!(authentication.getPrincipal() instanceof OidcUser user)) {
			return Set.of();
		}
		Object claim = user.getClaims().get(this.groupProperties.claim());
		if (claim instanceof Collection<?> values) {
			Set<String> groups = new LinkedHashSet<>();
			for (Object value : values) {
				groups.add(String.valueOf(value));
			}
			return groups;
		}
		if (claim instanceof String value && !value.isBlank()) {
			return Set.of(value);
		}
		return Set.of();
	}

	/**
	 * The limit that applies to a user.
	 *
	 * @param maxHours the longest accepted token lifetime in hours; 0 when no token can
	 * be issued
	 * @param limitingGroups the groups that set the limit; empty when no configured group
	 * applies
	 */
	public record ValidityLimit(long maxHours, Set<String> limitingGroups) {
	}

}
