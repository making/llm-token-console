package am.ik.llmtoken.token;

import am.ik.llmtoken.AudienceProperties;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;

/**
 * Derives the audience of an issued token from the user name and a configured suffix. The
 * user name comes from the configured OIDC claim, falling back to the authentication name
 * when the claim is absent.
 */
@Service
public class AudienceResolver {

	private final AudienceProperties properties;

	public AudienceResolver(AudienceProperties properties) {
		this.properties = properties;
	}

	/**
	 * Resolve the audience for the authenticated user.
	 * @param authentication the authenticated user
	 * @return the user name followed by the configured suffix
	 */
	public String resolve(Authentication authentication) {
		return username(authentication) + this.properties.suffix();
	}

	private String username(Authentication authentication) {
		if (authentication.getPrincipal() instanceof OidcUser user) {
			Object claim = user.getClaims().get(this.properties.usernameClaim());
			if (claim instanceof String value && !value.isBlank()) {
				return value;
			}
		}
		return authentication.getName();
	}

}
