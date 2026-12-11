package am.ik.llmtoken.exchange;

/**
 * How a bound claim value is matched against the external token.
 */
public enum BoundClaimsType {

	/** Exact string equality. */
	STRING,

	/** Glob matching where {@code *} and {@code ?} do not cross {@code /}. */
	GLOB

}
