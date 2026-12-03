package am.ik.llmtoken;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * How the audience of an issued token is derived from the user.
 *
 * @param usernameClaim the OIDC claim that carries the user name
 * @param suffix the suffix appended to the user name, e.g. {@code .llm.example.com}
 */
@ConfigurationProperties(prefix = "llm-token.audience")
public record AudienceProperties(@DefaultValue("preferred_username") String usernameClaim,
		@DefaultValue("") String suffix) {
}
