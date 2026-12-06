package am.ik.llmtoken.oidc.web;

import java.util.List;
import java.util.Map;

import am.ik.llmtoken.LlmTokenProperties;
import am.ik.llmtoken.token.LlmTokenClaims;
import am.ik.llmtoken.token.TokenSigner;
import com.nimbusds.jose.jwk.JWKSet;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Publishes the discovery document and the JWKS that an LLM API uses to validate the
 * tokens issued by this console.
 */
@RestController
public class OidcController {

	private final TokenSigner tokenSigner;

	private final LlmTokenProperties properties;

	public OidcController(TokenSigner tokenSigner, LlmTokenProperties properties) {
		this.tokenSigner = tokenSigner;
		this.properties = properties;
	}

	@GetMapping(path = "/.well-known/openid-configuration")
	public Map<String, Object> openIdConfiguration(UriComponentsBuilder builder) {
		String issuer = this.properties.issuerOr(builder.replacePath("").build().toString());
		return Map.of("issuer", issuer, "jwks_uri", issuer + "/openid/v1/jwks", "response_types_supported",
				List.of("id_token"), "subject_types_supported", List.of("public"),
				"id_token_signing_alg_values_supported", List.of("RS256"), "scopes_supported",
				List.of("openid", LlmTokenClaims.SCOPE), "claims_supported",
				List.of("iss", "sub", "aud", "exp", "iat", "jti", "scope"));
	}

	@GetMapping(path = "/openid/v1/jwks")
	public Map<String, Object> jwks() {
		return new JWKSet(this.tokenSigner.publicJwk()).toJSONObject();
	}

}
