package am.ik.llmtoken.exchange;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Selects the exchange role that the verified external token satisfies. All configured
 * bound claims must match; the patterns of one claim are alternatives.
 */
@Service
public class RoleMatcher {

	private final ExchangeProperties properties;

	private final ClaimMatcher claimMatcher;

	public RoleMatcher(ExchangeProperties properties, ClaimMatcher claimMatcher) {
		this.properties = properties;
		this.claimMatcher = claimMatcher;
	}

	/**
	 * Find the single role that matches the token.
	 * @param issuer the verified issuer
	 * @param jwt the verified token
	 * @return the matching role, or empty when none matches
	 * @throws TokenExchangeException when more than one role matches
	 */
	public Optional<RoleMatch> match(String issuer, Jwt jwt) {
		List<RoleMatch> matches = new ArrayList<>();
		for (Map.Entry<String, ExchangeProperties.Role> entry : this.properties.roles().entrySet()) {
			ExchangeProperties.Role role = entry.getValue();
			if (role.issuer().equals(issuer) && audienceMatches(role, jwt) && claimsMatch(role, jwt)) {
				matches.add(new RoleMatch(entry.getKey(), role));
			}
		}
		if (matches.size() > 1) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.AMBIGUOUS_ROLE,
					"More than one exchange role matches the external token.");
		}
		return matches.stream().findFirst();
	}

	private static boolean audienceMatches(ExchangeProperties.Role role, Jwt jwt) {
		List<String> audiences = jwt.getAudience();
		if (audiences == null) {
			return false;
		}
		for (String bound : role.boundAudiences()) {
			if (audiences.contains(bound)) {
				return true;
			}
		}
		return false;
	}

	private boolean claimsMatch(ExchangeProperties.Role role, Jwt jwt) {
		for (Map.Entry<String, List<String>> entry : role.boundClaims().entrySet()) {
			Object value = jwt.getClaims().get(entry.getKey());
			if (value == null || !valueMatches(role.boundClaimsType(), entry.getValue(), value)) {
				return false;
			}
		}
		return true;
	}

	private boolean valueMatches(BoundClaimsType type, List<String> patterns, Object value) {
		if (value instanceof Collection<?> values) {
			for (Object element : values) {
				if (matchesAny(type, patterns, String.valueOf(element))) {
					return true;
				}
			}
			return false;
		}
		return matchesAny(type, patterns, String.valueOf(value));
	}

	private boolean matchesAny(BoundClaimsType type, List<String> patterns, String value) {
		for (String pattern : patterns) {
			if (this.claimMatcher.matches(type, pattern, value)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * A role that matched the token.
	 *
	 * @param name the configured role name
	 * @param role the role
	 */
	public record RoleMatch(String name, ExchangeProperties.Role role) {
	}

}
