package am.ik.llmtoken;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the issued tokens.
 *
 * @param maxValidityHours the longest token lifetime the console accepts
 * @param issuer the public base URL to advertise as the OIDC issuer and the JWT
 * {@code iss}; when blank the request host is used
 */
@ConfigurationProperties(prefix = "llm-token")
public record LlmTokenProperties(@DefaultValue("8760") long maxValidityHours, @DefaultValue("") String issuer) {

	/**
	 * Returns the configured issuer, or {@code fallback} when none is configured.
	 * @param fallback the request-derived issuer
	 * @return the issuer to advertise
	 */
	public String issuerOr(String fallback) {
		return (this.issuer == null || this.issuer.isBlank()) ? fallback : this.issuer;
	}

}
