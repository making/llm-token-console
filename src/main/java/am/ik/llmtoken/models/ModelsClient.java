package am.ik.llmtoken.models;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import am.ik.llmtoken.LlmApiProperties;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import tools.jackson.databind.JsonNode;

/**
 * Lists the models an issued token can call by querying the LLM API's {@code /v1/models}
 * endpoint with that token.
 *
 * <p>
 * The API host is {@code https://<audience>} unless {@code llm-token.api.base-url} is
 * set, so the token is only sent to the host it was issued for.
 */
@Service
public class ModelsClient {

	private static final Logger logger = LoggerFactory.getLogger(ModelsClient.class);

	private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);

	private static final Duration READ_TIMEOUT = Duration.ofSeconds(3);

	private final RestClient restClient;

	private final LlmApiProperties properties;

	public ModelsClient(RestClient.Builder restClientBuilder, LlmApiProperties properties) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(CONNECT_TIMEOUT);
		requestFactory.setReadTimeout(READ_TIMEOUT);
		this.restClient = restClientBuilder.requestFactory(requestFactory).build();
		this.properties = properties;
	}

	/**
	 * List the models the given token can call.
	 * @param audience the audience of the token, i.e. the API host when no base URL is
	 * configured
	 * @param token the issued token, sent as a bearer token
	 * @return the model IDs, or empty when the LLM API cannot be reached
	 */
	public Optional<List<String>> listModels(String audience, String token) {
		return baseUri(audience).flatMap(baseUri -> fetch(baseUri, token));
	}

	/**
	 * The base URL of the LLM API for the given audience.
	 * @param audience the audience of the issued token
	 * @return the URL without a trailing slash, or empty when it cannot be derived
	 */
	public Optional<String> baseUrl(String audience) {
		return baseUri(audience).map(URI::toString);
	}

	private Optional<List<String>> fetch(URI baseUri, String token) {
		URI uri = UriComponentsBuilder.fromUri(baseUri).path("/v1/models").build().toUri();
		try {
			JsonNode body = this.restClient.get()
				.uri(uri)
				.header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
				.accept(MediaType.APPLICATION_JSON)
				.retrieve()
				.body(JsonNode.class);
			return Optional.of(modelIds(body));
		}
		catch (RestClientException | IllegalArgumentException e) {
			logger.warn("Failed to list the models of {}: {}", uri, e.getMessage());
			return Optional.empty();
		}
	}

	private static List<String> modelIds(@Nullable JsonNode body) {
		if (body == null) {
			return List.of();
		}
		List<String> modelIds = new ArrayList<>();
		for (JsonNode model : body.path("data")) {
			String id = model.path("id").asString("");
			if (!id.isBlank()) {
				modelIds.add(id);
			}
		}
		return List.copyOf(modelIds);
	}

	private Optional<URI> baseUri(String audience) {
		String configured = this.properties.baseUrl();
		if (StringUtils.hasText(configured)) {
			return toHttpUri(configured);
		}
		return toHttpUri("https://" + audience).filter(uri -> audience.equalsIgnoreCase(uri.getHost()));
	}

	private static Optional<URI> toHttpUri(String value) {
		String normalized = value.strip();
		while (normalized.endsWith("/")) {
			normalized = normalized.substring(0, normalized.length() - 1);
		}
		try {
			URI uri = URI.create(normalized);
			boolean http = "https".equals(uri.getScheme()) || "http".equals(uri.getScheme());
			return http && StringUtils.hasText(uri.getHost()) ? Optional.of(uri) : Optional.empty();
		}
		catch (IllegalArgumentException e) {
			return Optional.empty();
		}
	}

}
