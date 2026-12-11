package am.ik.llmtoken.exchange;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import am.ik.llmtoken.mockoidc.MockOidcServer;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class TokenExchangeTest {

	static final MockOidcServer MOCK_OIDC_SERVER = new MockOidcServer(0, "llm-token-console");

	static {
		MOCK_OIDC_SERVER.run();
	}

	@LocalServerPort
	int port;

	@Autowired
	RestTestClient client;

	@DynamicPropertySource
	static void registerProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.security.oauth2.client.registration.oidc.provider", () -> "oidc");
		registry.add("spring.security.oauth2.client.registration.oidc.client-id", () -> "llm-token-console");
		registry.add("spring.security.oauth2.client.registration.oidc.client-secret", () -> "mock-secret");
		registry.add("spring.security.oauth2.client.registration.oidc.client-name", () -> "Mock OIDC");
		registry.add("spring.security.oauth2.client.registration.oidc.scope", () -> "openid,email");
		registry.add("spring.security.oauth2.client.provider.oidc.issuer-uri", MOCK_OIDC_SERVER::issuer);
		registry.add("spring.security.oauth2.client.provider.oidc.user-name-attribute", () -> "email");
		registry.add("llm-token.issuer", () -> "https://console.example.com");
		registry.add("llm-token.exchange.enabled", () -> "true");
		registry.add("llm-token.exchange.max-validity", () -> "15m");
		registry.add("llm-token.exchange.roles[github].issuer", MOCK_OIDC_SERVER::issuer);
		registry.add("llm-token.exchange.roles[github].bound-audiences[0]", () -> "llm-token-console");
		registry.add("llm-token.exchange.roles[github].bound-claims-type", () -> "glob");
		registry.add("llm-token.exchange.roles[github].bound-claims.sub[0]", () -> "repo:making/*:ref:refs/heads/main");
		registry.add("llm-token.exchange.roles[github].bound-claims.sub[1]",
				() -> "repo:making/*:ref:refs/heads/develop");
		registry.add("llm-token.exchange.roles[github].user-claim", () -> "actor");
		registry.add("llm-token.exchange.roles[github].ttl", () -> "10m");
		registry.add("llm-token.exchange.roles[github].route", () -> "cicd");
	}

	@AfterAll
	static void close() {
		MOCK_OIDC_SERVER.close();
	}

	@Test
	void exchangesATrustedTokenForAShortLivedToken() throws Exception {
		String external = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "llm-token-console",
				"making", Instant.now().getEpochSecond() + 300);

		JsonNode response = exchange(external, HttpStatus.OK);

		assertThat(response.path("token_type").asString("")).isEqualTo("Bearer");
		assertThat(response.path("expires_in").asLong()).isEqualTo(600);
		assertThat(response.path("scope").asString("")).isEqualTo("llm:invoke");
		assertThat(response.path("audience").asString("")).isEqualTo("cicd");
		SignedJWT jwt = SignedJWT.parse(response.path("access_token").asString(""));
		JWTClaimsSet claims = jwt.getJWTClaimsSet();
		assertThat(claims.getIssuer()).isEqualTo("https://console.example.com");
		assertThat(claims.getSubject()).isEqualTo("making");
		assertThat(claims.getAudience()).containsExactly("cicd");
		assertThat(claims.getStringClaim("scope")).isEqualTo("llm:invoke");
		assertThat(claims.getStringClaim("ci_issuer")).isEqualTo(MOCK_OIDC_SERVER.issuer());
		assertThat(claims.getStringClaim("ci_rule")).isEqualTo("github");
		assertThat(Duration.between(claims.getIssueTime().toInstant(), claims.getExpirationTime().toInstant()))
			.isEqualTo(Duration.ofMinutes(10));
	}

	@Test
	void usesTheRequestedTtl() throws Exception {
		String external = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "llm-token-console",
				"making", Instant.now().getEpochSecond() + 300);

		JsonNode response = exchange(external, "?ttl=15m", HttpStatus.OK);

		assertThat(response.path("expires_in").asLong()).isEqualTo(900);
		JWTClaimsSet claims = SignedJWT.parse(response.path("access_token").asString("")).getJWTClaimsSet();
		assertThat(Duration.between(claims.getIssueTime().toInstant(), claims.getExpirationTime().toInstant()))
			.isEqualTo(Duration.ofMinutes(15));
	}

	@Test
	void rejectsATtlAboveTheMaximum() {
		String external = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "llm-token-console",
				"making", Instant.now().getEpochSecond() + 300);

		assertThat(exchange(external, "?ttl=20m", HttpStatus.BAD_REQUEST).path("error").asString(""))
			.isEqualTo("invalid_request");
	}

	@Test
	void rejectsAMalformedTtl() {
		String external = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "llm-token-console",
				"making", Instant.now().getEpochSecond() + 300);

		assertThat(exchange(external, "?ttl=soon", HttpStatus.BAD_REQUEST).path("error").asString(""))
			.isEqualTo("invalid_request");
	}

	@Test
	void rejectsATokenThatDoesNotMatchTheRole() {
		String wrongRepository = token(MOCK_OIDC_SERVER.issuer(), "repo:other/repo:ref:refs/heads/main",
				"llm-token-console", "making", Instant.now().getEpochSecond() + 300);
		assertThat(exchange(wrongRepository, HttpStatus.FORBIDDEN).path("error").asString(""))
			.isEqualTo("access_denied");

		String wrongAudience = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "other",
				"making", Instant.now().getEpochSecond() + 300);
		assertThat(exchange(wrongAudience, HttpStatus.FORBIDDEN).path("error").asString("")).isEqualTo("access_denied");
	}

	@Test
	void rejectsAReplayedToken() {
		String external = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "llm-token-console",
				"making", Instant.now().getEpochSecond() + 300);

		exchange(external, HttpStatus.OK);

		assertThat(exchange(external, HttpStatus.UNAUTHORIZED).path("error").asString("")).isEqualTo("invalid_token");
	}

	@Test
	void rejectsAnExpiredToken() {
		String external = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "llm-token-console",
				"making", Instant.now().getEpochSecond() - 120);

		assertThat(exchange(external, HttpStatus.UNAUTHORIZED).path("error").asString("")).isEqualTo("invalid_token");
	}

	@Test
	void rejectsAnUnknownIssuer() {
		String external = token("https://unknown.example.com", "repo:making/repo:ref:refs/heads/main",
				"llm-token-console", "making", Instant.now().getEpochSecond() + 300);

		assertThat(exchange(external, HttpStatus.UNAUTHORIZED).path("error").asString("")).isEqualTo("invalid_token");
	}

	@Test
	void rejectsATokenWithoutTheUserClaim() {
		String external = token(MOCK_OIDC_SERVER.issuer(), "repo:making/repo:ref:refs/heads/main", "llm-token-console",
				null, Instant.now().getEpochSecond() + 300);

		assertThat(exchange(external, HttpStatus.UNAUTHORIZED).path("error").asString("")).isEqualTo("invalid_token");
	}

	@Test
	void rejectsAMissingBearerToken() {
		this.client.post()
			.uri("/api/token-exchange")
			.exchange()
			.expectStatus()
			.isEqualTo(HttpStatus.BAD_REQUEST.value())
			.expectBody(JsonNode.class)
			.value(body -> assertThat(body.path("error").asString("")).isEqualTo("invalid_request"));
	}

	private JsonNode exchange(String externalToken, HttpStatus expectedStatus) {
		return exchange(externalToken, "", expectedStatus);
	}

	private JsonNode exchange(String externalToken, String query, HttpStatus expectedStatus) {
		return Objects.requireNonNull(this.client.post()
			.uri("/api/token-exchange" + query)
			.header(HttpHeaders.AUTHORIZATION, "Bearer " + externalToken)
			.exchange()
			.expectStatus()
			.isEqualTo(expectedStatus.value())
			.expectBody(JsonNode.class)
			.returnResult()
			.getResponseBody());
	}

	private static String token(String issuer, String sub, String audience, @Nullable String actor, long expiresAt) {
		long now = Instant.now().getEpochSecond();
		Map<String, Object> claims = new LinkedHashMap<>();
		claims.put("iss", issuer);
		claims.put("sub", sub);
		claims.put("aud", List.of(audience));
		if (actor != null) {
			claims.put("actor", actor);
		}
		claims.put("iat", now);
		claims.put("exp", expiresAt);
		claims.put("jti", UUID.randomUUID().toString());
		return MOCK_OIDC_SERVER.mintToken(claims);
	}

}
