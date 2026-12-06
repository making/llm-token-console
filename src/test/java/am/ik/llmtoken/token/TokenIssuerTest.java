package am.ik.llmtoken.token;

import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;

import am.ik.llmtoken.JwtProperties;
import am.ik.llmtoken.LlmTokenProperties;
import am.ik.llmtoken.token.TokenIssuer.TokenRequest;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TokenIssuerTest {

	private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

	private final TokenIssuer tokenIssuer = new TokenIssuer(new TokenSigner(new JwtProperties(null, null)),
			new LlmTokenProperties(24, ""), InstantSource.fixed(NOW));

	@Test
	void issuesClaimsInTheRequestedRange() throws Exception {
		SignedJWT jwt = SignedJWT.parse(this.tokenIssuer.issue(request(Duration.ofHours(6))));
		JWTClaimsSet claims = jwt.getJWTClaimsSet();

		assertThat(claims.getIssuer()).isEqualTo("https://console.example.com");
		assertThat(claims.getSubject()).isEqualTo("alice@example.com");
		assertThat(claims.getAudience()).containsExactly("alice.llm.example.com");
		assertThat(claims.getStringClaim("scope")).isEqualTo("llm:invoke");
		assertThat(claims.getIssueTime().toInstant()).isEqualTo(NOW);
		assertThat(claims.getExpirationTime().toInstant()).isEqualTo(NOW.plus(Duration.ofHours(6)));
		assertThat(claims.getJWTID()).isNotBlank();
	}

	@Test
	void rejectsValidityOutsideTheAcceptedRange() {
		assertThatThrownBy(() -> this.tokenIssuer.issue(request(Duration.ofMinutes(1))))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> this.tokenIssuer.issue(request(Duration.ofHours(25))))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private TokenRequest request(Duration validity) {
		return TokenRequest.builder()
			.issuer("https://console.example.com")
			.subject("alice@example.com")
			.audience("alice.llm.example.com")
			.validity(validity)
			.build();
	}

}
