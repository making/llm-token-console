package am.ik.llmtoken;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the issued tokens.
 *
 * @param maxValidityHours the longest token lifetime the console accepts
 */
@ConfigurationProperties(prefix = "llm-token")
public record LlmTokenProperties(@DefaultValue("8760") long maxValidityHours) {
}
