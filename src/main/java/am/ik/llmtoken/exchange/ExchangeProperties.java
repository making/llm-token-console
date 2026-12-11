package am.ik.llmtoken.exchange;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the CI token exchange. The roles mirror Vault JWT auth roles: a token is
 * accepted when its issuer is trusted, its audience is bound, and its claims match.
 *
 * @param enabled whether the exchange endpoint is enabled
 * @param maxValidity the longest lifetime of an exchanged token
 * @param roles the trusted roles, keyed by role name
 */
@ConfigurationProperties(prefix = "llm-token.exchange")
public record ExchangeProperties(@DefaultValue("false") boolean enabled, @DefaultValue("15m") Duration maxValidity,
		@DefaultValue Map<String, Role> roles) {

	public ExchangeProperties {
		roles = roles == null ? Map.of() : Map.copyOf(roles);
	}

	/**
	 * A trusted external OIDC role.
	 *
	 * @param issuer the issuer URL of the external OIDC provider
	 * @param boundAudiences the accepted values of the external token's {@code aud}
	 * @param boundClaimsType how the bound claim values are matched
	 * @param boundClaims the required claim values, keyed by claim name
	 * @param userClaim the claim used as the issued token's {@code sub}
	 * @param ttl the lifetime of the issued token; when null, the global maximum is used
	 * @param route the {@code aud} of the issued token, i.e. the LLM API route
	 */
	public record Role(String issuer, List<String> boundAudiences,
			@DefaultValue("string") BoundClaimsType boundClaimsType, Map<String, List<String>> boundClaims,
			@DefaultValue("sub") String userClaim, @Nullable Duration ttl, String route) {

		public Role {
			boundAudiences = boundAudiences == null ? List.of() : List.copyOf(boundAudiences);
			boundClaimsType = boundClaimsType == null ? BoundClaimsType.STRING : boundClaimsType;
			boundClaims = boundClaims == null ? Map.of() : Map.copyOf(boundClaims);
			userClaim = (userClaim == null || userClaim.isBlank()) ? "sub" : userClaim;
		}

		public static Builder builder() {
			return new Builder();
		}

		public static final class Builder {

			@Nullable private String issuer;

			@Nullable private List<String> boundAudiences;

			private BoundClaimsType boundClaimsType = BoundClaimsType.STRING;

			@Nullable private Map<String, List<String>> boundClaims;

			private String userClaim = "sub";

			@Nullable private Duration ttl;

			@Nullable private String route;

			private Builder() {
			}

			public Builder issuer(String issuer) {
				this.issuer = issuer;
				return this;
			}

			public Builder boundAudiences(List<String> boundAudiences) {
				this.boundAudiences = boundAudiences;
				return this;
			}

			public Builder boundClaimsType(BoundClaimsType boundClaimsType) {
				this.boundClaimsType = boundClaimsType;
				return this;
			}

			public Builder boundClaims(Map<String, List<String>> boundClaims) {
				this.boundClaims = boundClaims;
				return this;
			}

			public Builder userClaim(String userClaim) {
				this.userClaim = userClaim;
				return this;
			}

			public Builder ttl(@Nullable Duration ttl) {
				this.ttl = ttl;
				return this;
			}

			public Builder route(String route) {
				this.route = route;
				return this;
			}

			public Role build() {
				return new Role(Objects.requireNonNull(this.issuer, "issuer is required"),
						Objects.requireNonNull(this.boundAudiences, "boundAudiences is required"), this.boundClaimsType,
						Objects.requireNonNull(this.boundClaims, "boundClaims is required"), this.userClaim, this.ttl,
						Objects.requireNonNull(this.route, "route is required"));
			}

		}

	}

	public static Builder builder() {
		return new Builder();
	}

	public static final class Builder {

		private boolean enabled;

		@Nullable private Duration maxValidity;

		@Nullable private Map<String, Role> roles;

		private Builder() {
		}

		public Builder enabled(boolean enabled) {
			this.enabled = enabled;
			return this;
		}

		public Builder maxValidity(Duration maxValidity) {
			this.maxValidity = maxValidity;
			return this;
		}

		public Builder roles(Map<String, Role> roles) {
			this.roles = roles;
			return this;
		}

		public ExchangeProperties build() {
			return new ExchangeProperties(this.enabled,
					Objects.requireNonNull(this.maxValidity, "maxValidity is required"),
					Objects.requireNonNull(this.roles, "roles is required"));
		}

	}

}
