package am.ik.llmtoken.token;

/**
 * Claim values shared by the token issuer and the LLM API that validates the tokens.
 */
public final class LlmTokenClaims {

	/** The OAuth scope granted to an issued token. */
	public static final String SCOPE = "llm:invoke";

	private LlmTokenClaims() {
	}

}
