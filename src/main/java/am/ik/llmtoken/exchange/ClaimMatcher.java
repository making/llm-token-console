package am.ik.llmtoken.exchange;

import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

/**
 * Matches a bound claim value with exact string equality or a glob. In a glob, {@code *}
 * and {@code ?} do not cross {@code /}, matching Vault's {@code path.Match} behavior.
 */
@Component
public class ClaimMatcher {

	private final ConcurrentHashMap<String, Pattern> globs = new ConcurrentHashMap<>();

	/**
	 * Match the value.
	 * @param type the matching type
	 * @param pattern the configured pattern
	 * @param value the claim value
	 * @return whether the value matches
	 */
	public boolean matches(BoundClaimsType type, String pattern, String value) {
		return type == BoundClaimsType.GLOB ? glob(pattern).matcher(value).matches() : pattern.equals(value);
	}

	private Pattern glob(String pattern) {
		return this.globs.computeIfAbsent(pattern, ClaimMatcher::compile);
	}

	static Pattern compile(String glob) {
		StringBuilder regex = new StringBuilder("^");
		for (int i = 0; i < glob.length(); i++) {
			char c = glob.charAt(i);
			switch (c) {
				case '*' -> regex.append("[^/]*");
				case '?' -> regex.append("[^/]");
				case '\\' -> {
					if (i + 1 < glob.length()) {
						regex.append(Pattern.quote(String.valueOf(glob.charAt(++i))));
					}
					else {
						regex.append("\\\\");
					}
				}
				default -> regex.append(Pattern.quote(String.valueOf(c)));
			}
		}
		return Pattern.compile(regex.append('$').toString());
	}

}
