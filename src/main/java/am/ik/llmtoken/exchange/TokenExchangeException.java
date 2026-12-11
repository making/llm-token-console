package am.ik.llmtoken.exchange;

/**
 * A failure of the token exchange. The error code maps to the HTTP response.
 */
public class TokenExchangeException extends RuntimeException {

	private final ErrorCode code;

	public TokenExchangeException(ErrorCode code, String message) {
		super(message);
		this.code = code;
	}

	public ErrorCode code() {
		return this.code;
	}

	/**
	 * The exchange failure kinds.
	 */
	public enum ErrorCode {

		/** The request is malformed. */
		INVALID_REQUEST,

		/** The external token is invalid, expired, replayed or from an unknown issuer. */
		INVALID_TOKEN,

		/** The token does not satisfy any role. */
		ACCESS_DENIED,

		/** The issuer's discovery document or JWKS is unreachable. */
		TEMPORARILY_UNAVAILABLE,

		/** The exchange is disabled. */
		DISABLED,

		/** More than one role matches the token. */
		AMBIGUOUS_ROLE

	}

}
