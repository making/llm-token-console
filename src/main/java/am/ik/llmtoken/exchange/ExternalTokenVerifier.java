package am.ik.llmtoken.exchange;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.jwk.source.RemoteJWKSet;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jose.util.Resource;
import com.nimbusds.jose.util.ResourceRetriever;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/**
 * Verifies external OIDC tokens against the issuer's discovery document and JWKS. The
 * decoders are cached per issuer; the JWKS is refreshed by Nimbus when an unknown key ID
 * appears.
 */
@Service
public class ExternalTokenVerifier {

	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

	private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

	private static final Duration CLOCK_SKEW = Duration.ofSeconds(60);

	private final RestClient restClient;

	private final InstantSource instantSource;

	private final Map<String, JwtDecoder> decoders = new ConcurrentHashMap<>();

	public ExternalTokenVerifier(RestClient.Builder restClientBuilder, InstantSource instantSource) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
		requestFactory.setReadTimeout(READ_TIMEOUT);
		this.restClient = restClientBuilder.requestFactory(requestFactory).build();
		this.instantSource = instantSource;
	}

	/**
	 * Verify the token against the given issuer.
	 * @param token the serialized external token
	 * @param issuer the issuer selected from the token's unverified {@code iss}
	 * @return the verified token
	 * @throws TokenExchangeException when the issuer is unreachable or the token is
	 * invalid
	 */
	public Jwt verify(String token, String issuer) {
		JwtDecoder decoder = this.decoders.get(issuer);
		if (decoder == null) {
			JwtDecoder created = createDecoder(issuer);
			JwtDecoder existing = this.decoders.putIfAbsent(issuer, created);
			decoder = existing != null ? existing : created;
		}
		try {
			return decoder.decode(token);
		}
		catch (JwtException e) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.INVALID_TOKEN,
					"The external token is not valid.");
		}
	}

	private JwtDecoder createDecoder(String issuer) {
		String discoveryUrl = issuer + "/.well-known/openid-configuration";
		JsonNode discovery;
		try {
			discovery = this.restClient.get().uri(discoveryUrl).retrieve().body(JsonNode.class);
		}
		catch (RestClientException e) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.TEMPORARILY_UNAVAILABLE,
					"Failed to read the discovery document of " + issuer + ".");
		}
		if (discovery == null) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.TEMPORARILY_UNAVAILABLE,
					"The discovery document of " + issuer + " is empty.");
		}
		String discoveredIssuer = discovery.path("issuer").asString("");
		String jwksUri = discovery.path("jwks_uri").asString("");
		if (!issuer.equals(discoveredIssuer) || jwksUri.isBlank()) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.TEMPORARILY_UNAVAILABLE,
					"The discovery document of " + issuer + " is not usable.");
		}
		URL jwksUrl;
		try {
			jwksUrl = URI.create(jwksUri).toURL();
		}
		catch (MalformedURLException | IllegalArgumentException e) {
			throw new TokenExchangeException(TokenExchangeException.ErrorCode.TEMPORARILY_UNAVAILABLE,
					"The JWKS URI of " + issuer + " is not usable.");
		}
		JWKSource<SecurityContext> jwkSource = new RemoteJWKSet<>(jwksUrl,
				new RestClientResourceRetriever(this.restClient));
		DefaultJWTProcessor<SecurityContext> processor = new DefaultJWTProcessor<>();
		processor.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256, jwkSource));
		NimbusJwtDecoder decoder = new NimbusJwtDecoder(processor);
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(issuer),
				new IssuedAtValidator(this.instantSource)));
		return decoder;
	}

	/**
	 * Fetches the JWKS with the same timeouts as the discovery document.
	 */
	static final class RestClientResourceRetriever implements ResourceRetriever {

		private final RestClient restClient;

		RestClientResourceRetriever(RestClient restClient) {
			this.restClient = restClient;
		}

		@Override
		public Resource retrieveResource(URL url) throws IOException {
			try {
				ResponseEntity<String> response = this.restClient.get()
					.uri(url.toURI())
					.retrieve()
					.toEntity(String.class);
				String body = Objects.requireNonNull(response.getBody(), "The JWKS response is empty.");
				MediaType contentType = response.getHeaders().getContentType();
				return new Resource(body,
						contentType != null ? contentType.toString() : MediaType.APPLICATION_JSON_VALUE);
			}
			catch (URISyntaxException e) {
				throw new IOException("Invalid JWKS URL " + url, e);
			}
			catch (RestClientException e) {
				throw new IOException("Failed to fetch the JWKS from " + url, e);
			}
		}

	}

	/**
	 * Rejects a token whose {@code iat} is in the future. The default timestamp validator
	 * checks {@code exp} and {@code nbf} only.
	 */
	static final class IssuedAtValidator implements OAuth2TokenValidator<Jwt> {

		private final InstantSource instantSource;

		IssuedAtValidator(InstantSource instantSource) {
			this.instantSource = instantSource;
		}

		@Override
		public OAuth2TokenValidatorResult validate(Jwt token) {
			Instant issuedAt = token.getIssuedAt();
			if (issuedAt == null) {
				return OAuth2TokenValidatorResult
					.failure(new OAuth2Error("invalid_token", "The token has no iat claim.", null));
			}
			if (issuedAt.isAfter(this.instantSource.instant().plus(CLOCK_SKEW))) {
				return OAuth2TokenValidatorResult
					.failure(new OAuth2Error("invalid_token", "The token was issued in the future.", null));
			}
			return OAuth2TokenValidatorResult.success();
		}

	}

}
