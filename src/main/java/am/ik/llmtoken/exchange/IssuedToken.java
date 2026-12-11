package am.ik.llmtoken.exchange;

import java.time.Duration;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * The result of a successful exchange.
 *
 * @param token the serialized LLM token
 * @param validity the token lifetime
 * @param audience the token audience, i.e. the LLM API route
 */
public record IssuedToken(String token, Duration validity, String audience) {

	public static Builder builder() {
		return new Builder();
	}

	public static final class Builder {

		@Nullable private String token;

		@Nullable private Duration validity;

		@Nullable private String audience;

		private Builder() {
		}

		public Builder token(String token) {
			this.token = token;
			return this;
		}

		public Builder validity(Duration validity) {
			this.validity = validity;
			return this;
		}

		public Builder audience(String audience) {
			this.audience = audience;
			return this;
		}

		public IssuedToken build() {
			return new IssuedToken(Objects.requireNonNull(this.token, "token is required"),
					Objects.requireNonNull(this.validity, "validity is required"),
					Objects.requireNonNull(this.audience, "audience is required"));
		}

	}

}
