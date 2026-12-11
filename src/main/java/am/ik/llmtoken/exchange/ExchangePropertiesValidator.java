package am.ik.llmtoken.exchange;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import am.ik.llmtoken.token.TokenIssuer;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Validates the exchange configuration at startup so that a bad role fails the
 * application instead of the first CI run.
 */
@Component
public class ExchangePropertiesValidator implements InitializingBean {

	private static final Duration MAX_VALIDITY = Duration.ofHours(2);

	private static final Pattern ROUTE = Pattern.compile("[A-Za-z0-9._-]+");

	private final ExchangeProperties properties;

	public ExchangePropertiesValidator(ExchangeProperties properties) {
		this.properties = properties;
	}

	@Override
	public void afterPropertiesSet() {
		if (!this.properties.enabled()) {
			return;
		}
		if (this.properties.maxValidity().compareTo(TokenIssuer.MIN_VALIDITY) < 0
				|| this.properties.maxValidity().compareTo(MAX_VALIDITY) > 0) {
			throw new IllegalStateException("llm-token.exchange.max-validity must be between 5 minutes and 2 hours.");
		}
		if (this.properties.roles().isEmpty()) {
			throw new IllegalStateException("llm-token.exchange.roles must not be empty when the exchange is enabled.");
		}
		for (Map.Entry<String, ExchangeProperties.Role> entry : this.properties.roles().entrySet()) {
			validateRole(entry.getKey(), entry.getValue());
		}
	}

	private void validateRole(String name, ExchangeProperties.Role role) {
		String prefix = "llm-token.exchange.roles[" + name + "]";
		validateIssuer(prefix, role.issuer());
		if (role.boundAudiences().isEmpty()) {
			throw new IllegalStateException(prefix + ".bound-audiences must not be empty.");
		}
		for (String audience : role.boundAudiences()) {
			if (!StringUtils.hasText(audience)) {
				throw new IllegalStateException(prefix + ".bound-audiences must not contain a blank value.");
			}
		}
		if (role.boundClaims().isEmpty()) {
			throw new IllegalStateException(prefix + ".bound-claims must not be empty.");
		}
		for (Map.Entry<String, List<String>> claim : role.boundClaims().entrySet()) {
			if (!StringUtils.hasText(claim.getKey()) || claim.getValue().isEmpty()) {
				throw new IllegalStateException(prefix + ".bound-claims must map a claim to at least one pattern.");
			}
			for (String pattern : claim.getValue()) {
				if (!StringUtils.hasText(pattern)) {
					throw new IllegalStateException(prefix + ".bound-claims must not contain a blank pattern.");
				}
			}
		}
		if (!StringUtils.hasText(role.userClaim())) {
			throw new IllegalStateException(prefix + ".user-claim must not be blank.");
		}
		if (role.ttl() != null && (role.ttl().compareTo(TokenIssuer.MIN_VALIDITY) < 0
				|| role.ttl().compareTo(this.properties.maxValidity()) > 0)) {
			throw new IllegalStateException(prefix + ".ttl must be between 5 minutes and the global maximum.");
		}
		if (!StringUtils.hasText(role.route()) || !ROUTE.matcher(role.route()).matches()) {
			throw new IllegalStateException(prefix + ".route must match " + ROUTE.pattern() + ".");
		}
	}

	private static void validateIssuer(String prefix, String issuer) {
		if (!StringUtils.hasText(issuer)) {
			throw new IllegalStateException(prefix + ".issuer must not be blank.");
		}
		if (issuer.endsWith("/")) {
			throw new IllegalStateException(prefix + ".issuer must not end with a slash.");
		}
		URI uri;
		try {
			uri = URI.create(issuer);
		}
		catch (IllegalArgumentException e) {
			throw new IllegalStateException(prefix + ".issuer is not a valid URI.", e);
		}
		String scheme = uri.getScheme();
		String host = uri.getHost();
		boolean secure = "https".equalsIgnoreCase(scheme) || ("http".equalsIgnoreCase(scheme) && isLoopback(host));
		if (!secure || !StringUtils.hasText(host) || uri.getQuery() != null || uri.getFragment() != null) {
			throw new IllegalStateException(prefix + ".issuer must be an HTTPS URL (HTTP is allowed for loopback).");
		}
	}

	private static boolean isLoopback(String host) {
		return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "::1".equals(host)
				|| "[::1]".equals(host);
	}

}
