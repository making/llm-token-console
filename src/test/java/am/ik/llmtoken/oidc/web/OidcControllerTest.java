package am.ik.llmtoken.oidc.web;

import java.util.Map;

import am.ik.llmtoken.JwtProperties;
import am.ik.llmtoken.LlmTokenProperties;
import am.ik.llmtoken.token.TokenSigner;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

import static org.assertj.core.api.Assertions.assertThat;

class OidcControllerTest {

	private static final UriComponentsBuilder REQUEST = UriComponentsBuilder.fromUriString("https://request.example");

	private static final TokenSigner TOKEN_SIGNER = new TokenSigner(new JwtProperties(null, null));

	@Test
	void usesConfiguredIssuer() {
		OidcController controller = new OidcController(TOKEN_SIGNER,
				new LlmTokenProperties(24, "https://pinned.example"));

		Map<String, Object> metadata = controller.openIdConfiguration(REQUEST.cloneBuilder());

		assertThat(metadata).containsEntry("issuer", "https://pinned.example")
			.containsEntry("jwks_uri", "https://pinned.example/openid/v1/jwks");
	}

	@Test
	void fallsBackToRequestHost() {
		OidcController controller = new OidcController(TOKEN_SIGNER, new LlmTokenProperties(24, ""));

		Map<String, Object> metadata = controller.openIdConfiguration(REQUEST.cloneBuilder());

		assertThat(metadata).containsEntry("issuer", "https://request.example")
			.containsEntry("jwks_uri", "https://request.example/openid/v1/jwks");
	}

}
