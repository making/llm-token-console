package am.ik.llmtoken.exchange;

import java.text.ParseException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import am.ik.llmtoken.token.TokenIssuer;
import am.ik.llmtoken.token.TokenIssuer.TokenRequest;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;

/**
 * Exchanges a verified external OIDC token for a short-lived LLM token.
 */
@Service
public class TokenExchangeService {

	private final ExchangeProperties properties;

	private final ExternalTokenVerifier verifier;

	private final RoleMatcher roleMatcher;

	private final ReplayGuard replayGuard;

	private final TokenIssuer tokenIssuer;

	public TokenExchangeService(ExchangeProperties properties, ExternalTokenVerifier verifier, RoleMatcher roleMatcher,
			ReplayGuard replayGuard, TokenIssuer tokenIssuer) {
		this.properties = properties;
		this.verifier = verifier;
		this.roleMatcher = roleMatcher;
		this.replayGuard = replayGuard;
		this.tokenIssuer = tokenIssuer;
	}

	/**
	 * Exchange the external token.
	 * @param externalToken the serialized external OIDC token
	 * @param consoleIssuer the issuer of this console
	 * @return the issued LLM token
	 */
	public IssuedToken exchange(String externalToken, String consoleIssuer) {
		if (!this.properties.enabled()) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.DISABLED, "Token exchange is disabled.");
		}
		String issuer = issuerOf(externalToken);
		if (this.properties.roles().values().stream().noneMatch(role -> role.issuer().equals(issuer))) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.INVALID_TOKEN,
					"The external token issuer is not trusted.");
		}
		Jwt jwt = this.verifier.verify(externalToken, issuer);
		RoleMatcher.RoleMatch match = this.roleMatcher.match(issuer, jwt)
			.orElseThrow(() -> new TokenExchangeException(TokenExchangeException.ErrorCode.ACCESS_DENIED,
					"The external token does not match any exchange role."));
		String jti = jwt.getId();
		Instant expiresAt = jwt.getExpiresAt();
		if (jti == null || jti.isBlank() || expiresAt == null) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.INVALID_TOKEN,
					"The external token has no jti or exp claim.");
		}
		String subject = jwt.getClaimAsString(match.role().userClaim());
		if (subject == null || subject.isBlank()) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.INVALID_TOKEN,
					"The external token has no " + match.role().userClaim() + " claim.");
		}
		if (!this.replayGuard.register(issuer, jti, expiresAt)) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.INVALID_TOKEN,
					"The external token has already been exchanged.");
		}
		Duration validity = validity(match.role());
		String token = this.tokenIssuer.issue(TokenRequest.builder()
			.issuer(consoleIssuer)
			.subject(subject)
			.audience(match.role().route())
			.validity(validity)
			.additionalClaims(Map.of("ci_issuer", issuer, "ci_rule", match.name()))
			.build());
		return IssuedToken.builder().token(token).validity(validity).audience(match.role().route()).build();
	}

	private static String issuerOf(String externalToken) {
		try {
			String issuer = SignedJWT.parse(externalToken).getJWTClaimsSet().getIssuer();
			if (issuer == null || issuer.isBlank()) {
				throw new TokenExchangeException(TokenExchangeException.ErrorCode.INVALID_TOKEN,
						"The external token has no iss claim.");
			}
			return issuer;
		}
		catch (ParseException e) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.INVALID_TOKEN,
					"The external token is not a valid JWT.");
		}
	}

	private Duration validity(ExchangeProperties.Role role) {
		Duration ttl = role.ttl() != null ? role.ttl() : this.properties.maxValidity();
		return ttl.compareTo(this.properties.maxValidity()) > 0 ? this.properties.maxValidity() : ttl;
	}

}
