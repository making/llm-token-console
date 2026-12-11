package am.ik.llmtoken.exchange.web;

import java.time.Duration;
import java.util.Objects;

import am.ik.llmtoken.LlmTokenProperties;
import am.ik.llmtoken.exchange.IssuedToken;
import am.ik.llmtoken.exchange.TokenExchangeException;
import am.ik.llmtoken.exchange.TokenExchangeException.ErrorCode;
import am.ik.llmtoken.exchange.TokenExchangeService;
import am.ik.llmtoken.token.LlmTokenClaims;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.Nullable;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Exchanges a trusted external OIDC token for a short-lived LLM token.
 */
@RestController
@RequestMapping("/api")
@ImportRuntimeHints(TokenExchangeController.ExchangeHints.class)
public class TokenExchangeController {

	private final TokenExchangeService service;

	private final LlmTokenProperties properties;

	public TokenExchangeController(TokenExchangeService service, LlmTokenProperties properties) {
		this.service = service;
		this.properties = properties;
	}

	/**
	 * Exchange the bearer token.
	 * @param authorization the {@code Authorization} header
	 * @param ttl the requested lifetime, e.g. {@code 30m}; defaults to the role's ttl
	 * @param builder the request URL builder
	 * @return the issued token or an error
	 */
	@PostMapping("/token-exchange")
	public ResponseEntity<?> exchange(
			@RequestHeader(name = HttpHeaders.AUTHORIZATION, required = false) @Nullable String authorization,
			@RequestParam(name = "ttl", required = false) @Nullable String ttl, UriComponentsBuilder builder) {
		String externalToken = bearer(authorization);
		if (externalToken == null) {
			return error(HttpStatus.BAD_REQUEST, "invalid_request",
					"The Authorization header must carry a bearer token.");
		}
		Duration requestedTtl = null;
		if (ttl != null && !ttl.isBlank()) {
			try {
				requestedTtl = DurationStyle.detectAndParse(ttl);
			}
			catch (IllegalArgumentException e) {
				return error(HttpStatus.BAD_REQUEST, "invalid_request", "ttl must be a duration such as 30m or PT30M.");
			}
		}
		String consoleIssuer = this.properties.issuerOr(builder.replacePath("").build().toString());
		try {
			IssuedToken issued = this.service.exchange(externalToken, consoleIssuer, requestedTtl);
			TokenExchangeResponse response = TokenExchangeResponse.builder()
				.accessToken(issued.token())
				.tokenType("Bearer")
				.expiresIn(issued.validity().toSeconds())
				.scope(LlmTokenClaims.SCOPE)
				.audience(issued.audience())
				.build();
			return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.header(HttpHeaders.PRAGMA, "no-cache")
				.body(response);
		}
		catch (TokenExchangeException e) {
			return error(status(e.code()), e.code().name().toLowerCase(),
					Objects.requireNonNullElse(e.getMessage(), "Token exchange failed."));
		}
	}

	private static ResponseEntity<ErrorResponse> error(HttpStatus status, String error, String description) {
		ResponseEntity.BodyBuilder builder = ResponseEntity.status(status)
			.cacheControl(CacheControl.noStore())
			.header(HttpHeaders.PRAGMA, "no-cache");
		if (status == HttpStatus.UNAUTHORIZED) {
			builder.header(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"" + error + "\"");
		}
		return builder.body(new ErrorResponse(error, description));
	}

	private static HttpStatus status(ErrorCode code) {
		return switch (code) {
			case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
			case INVALID_TOKEN -> HttpStatus.UNAUTHORIZED;
			case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
			case TEMPORARILY_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
			case DISABLED -> HttpStatus.NOT_FOUND;
			case AMBIGUOUS_ROLE -> HttpStatus.INTERNAL_SERVER_ERROR;
		};
	}

	private static @Nullable String bearer(@Nullable String authorization) {
		if (authorization == null || !authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
			return null;
		}
		String token = authorization.substring(7).strip();
		return token.isEmpty() ? null : token;
	}

	/**
	 * The successful exchange response.
	 *
	 * @param accessToken the issued LLM token
	 * @param tokenType the token type
	 * @param expiresIn the lifetime in seconds
	 * @param scope the granted scope
	 * @param audience the token audience
	 */
	public record TokenExchangeResponse(@JsonProperty("access_token") String accessToken,
			@JsonProperty("token_type") String tokenType, @JsonProperty("expires_in") long expiresIn, String scope,
			String audience) {

		public static Builder builder() {
			return new Builder();
		}

		public static final class Builder {

			@Nullable private String accessToken;

			@Nullable private String tokenType;

			private long expiresIn;

			@Nullable private String scope;

			@Nullable private String audience;

			private Builder() {
			}

			public Builder accessToken(String accessToken) {
				this.accessToken = accessToken;
				return this;
			}

			public Builder tokenType(String tokenType) {
				this.tokenType = tokenType;
				return this;
			}

			public Builder expiresIn(long expiresIn) {
				this.expiresIn = expiresIn;
				return this;
			}

			public Builder scope(String scope) {
				this.scope = scope;
				return this;
			}

			public Builder audience(String audience) {
				this.audience = audience;
				return this;
			}

			public TokenExchangeResponse build() {
				return new TokenExchangeResponse(Objects.requireNonNull(this.accessToken, "accessToken is required"),
						Objects.requireNonNull(this.tokenType, "tokenType is required"), this.expiresIn,
						Objects.requireNonNull(this.scope, "scope is required"),
						Objects.requireNonNull(this.audience, "audience is required"));
			}

		}

	}

	/**
	 * The error response.
	 *
	 * @param error the error code
	 * @param errorDescription the human-readable description
	 */
	record ErrorResponse(String error, @JsonProperty("error_description") String errorDescription) {
	}

	/**
	 * Jackson reads the response records reflectively, which a native image cannot do
	 * unless the methods are registered.
	 */
	static class ExchangeHints implements RuntimeHintsRegistrar {

		@Override
		public void registerHints(RuntimeHints hints, @Nullable ClassLoader classLoader) {
			hints.reflection().registerType(TokenExchangeResponse.class, MemberCategory.INVOKE_PUBLIC_METHODS);
			hints.reflection().registerType(ErrorResponse.class, MemberCategory.INVOKE_PUBLIC_METHODS);
		}

	}

}
