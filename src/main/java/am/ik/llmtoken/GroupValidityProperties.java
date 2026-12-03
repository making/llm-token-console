package am.ik.llmtoken;

import java.time.Duration;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Per-group upper bounds of the token lifetime. A user may issue tokens up to the longest
 * bound among the groups they belong to.
 *
 * @param claim the OIDC claim that carries the group memberships
 * @param maxValidity the upper bound for each group, e.g. {@code 8h} or {@code 2d}; group
 * names that contain {@code .} or {@code @} must use the bracket notation
 */
@ConfigurationProperties(prefix = "llm-token.groups")
public record GroupValidityProperties(@DefaultValue("groups") String claim,
		@DefaultValue Map<String, Duration> maxValidity) {
}
