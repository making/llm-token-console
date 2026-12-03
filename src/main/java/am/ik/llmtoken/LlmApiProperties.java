package am.ik.llmtoken;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The LLM API whose model catalog the token page shows.
 *
 * @param baseUrl the base URL of the LLM API, e.g. {@code https://llm.example.com}; when
 * empty, the audience of the issued token is used as the host, i.e.
 * {@code https://<audience>}
 */
@ConfigurationProperties(prefix = "llm-token.api")
public record LlmApiProperties(@DefaultValue("") String baseUrl) {
}
