package am.ik.llmtoken.token;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

import am.ik.llmtoken.LlmTokenProperties;
import com.nimbusds.jwt.JWTClaimsSet;
import org.jspecify.annotations.Nullable;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.stereotype.Service;

/**
 * Issues the signed JWT that a user presents to the LLM API.
 */
@Service
public class TokenIssuer {

	/** The shortest token lifetime the console accepts. */
	public static final Duration MIN_VALIDITY = Duration.ofMinutes(5);

	private final TokenSigner tokenSigner;

	private final LlmTokenProperties properties;

	private final InstantSource instantSource;

	public TokenIssuer(TokenSigner tokenSigner, LlmTokenProperties properties, InstantSource instantSource) {
		this.tokenSigner = tokenSigner;
		this.properties = properties;
		this.instantSource = instantSource;
	}

	/**
	 * Issue a signed token for the given request.
	 * @param request the token request
	 * @return the serialized JWT
	 * @throws IllegalArgumentException when the validity is outside the accepted range
	 */
	public String issue(TokenRequest request) {
		Duration maxValidity = Duration.ofHours(this.properties.maxValidityHours());
		if (request.validity().compareTo(MIN_VALIDITY) < 0 || request.validity().compareTo(maxValidity) > 0) {
			throw new IllegalArgumentException("Token validity must be between %d minutes and %d hours."
				.formatted(MIN_VALIDITY.toMinutes(), this.properties.maxValidityHours()));
		}
		Instant issuedAt = this.instantSource.instant();
		JWTClaimsSet claimsSet = new JWTClaimsSet.Builder().issuer(request.issuer())
			.subject(request.subject())
			.audience(request.audience())
			.issueTime(Date.from(issuedAt))
			.expirationTime(Date.from(issuedAt.plus(request.validity())))
			.jwtID(UUID.randomUUID().toString())
			.claim(OAuth2ParameterNames.SCOPE, LlmTokenClaims.SCOPE)
			.build();
		return this.tokenSigner.sign(claimsSet).serialize();
	}

	/**
	 * A token issuance request.
	 *
	 * @param issuer the issuer URL of this console
	 * @param subject the user the token is issued to
	 * @param audience the resource identifier the token is issued for
	 * @param validity how long the token stays valid
	 */
	public record TokenRequest(String issuer, String subject, String audience, Duration validity) {

		public TokenRequest {
			Objects.requireNonNull(issuer, "issuer is required");
			Objects.requireNonNull(subject, "subject is required");
			Objects.requireNonNull(audience, "audience is required");
			Objects.requireNonNull(validity, "validity is required");
		}

		public static Builder builder() {
			return new Builder();
		}

		public static final class Builder {

			@Nullable private String issuer;

			@Nullable private String subject;

			@Nullable private String audience;

			@Nullable private Duration validity;

			private Builder() {
			}

			public Builder issuer(String issuer) {
				this.issuer = issuer;
				return this;
			}

			public Builder subject(String subject) {
				this.subject = subject;
				return this;
			}

			public Builder audience(String audience) {
				this.audience = audience;
				return this;
			}

			public Builder validity(Duration validity) {
				this.validity = validity;
				return this;
			}

			public TokenRequest build() {
				return new TokenRequest(Objects.requireNonNull(this.issuer, "issuer is required"),
						Objects.requireNonNull(this.subject, "subject is required"),
						Objects.requireNonNull(this.audience, "audience is required"),
						Objects.requireNonNull(this.validity, "validity is required"));
			}

		}

	}

}
