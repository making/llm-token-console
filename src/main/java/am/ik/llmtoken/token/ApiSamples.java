package am.ik.llmtoken.token;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

/**
 * Builds the curl samples shown after a token is issued. Each sample is a self-contained
 * script that assigns the API URL, the token and the model, then calls the API.
 *
 * @param apiUrl the base URL of the LLM API
 * @param token the issued token
 * @param models the models the token can call; when empty the sample keeps the model as a
 * placeholder
 */
public record ApiSamples(String apiUrl, String token, List<String> models) {

	private static final String CHAT_COMPLETIONS = """
			curl "$API_URL/v1/chat/completions" \\
			  -H "Authorization: Bearer $API_TOKEN" \\
			  -H "Content-Type: application/json" \\
			  -d '{
			        "model": "'"$API_MODEL"'",
			        "reasoning_effort": "low",
			        "messages": [{"role": "user", "content": "Hello!"}]
			      }'
			""";

	private static final String RESPONSES = """
			curl "$API_URL/v1/responses" \\
			  -H "Authorization: Bearer $API_TOKEN" \\
			  -H "Content-Type: application/json" \\
			  -d '{
			        "model": "'"$API_MODEL"'",
			        "reasoning": {"effort": "low"},
			        "input": "Hello!"
			      }'
			""";

	private static final String MESSAGES = """
			curl "$API_URL/v1/messages" \\
			  -H "Authorization: Bearer $API_TOKEN" \\
			  -H "anthropic-version: 2023-06-01" \\
			  -H "Content-Type: application/json" \\
			  -d '{
			        "model": "'"$API_MODEL"'",
			        "max_tokens": 2048,
			        "thinking": {"type": "adaptive"},
			        "output_config": {"effort": "low"},
			        "messages": [{"role": "user", "content": "Hello!"}]
			      }'
			""";

	private static final String CODEX_CONFIG = """
			# Put this in ~/.codex/config.toml
			model = "__MODEL__"
			model_provider = "llm-api"
			model_reasoning_effort = "low"

			[model_providers.llm-api]
			name = "LLM API"
			base_url = "__API_URL__/v1"
			wire_api = "responses"
			stream_idle_timeout_ms = 1000000
			env_key = "LLM_API_KEY"
			""";

	private static final String CODEX_COMMAND = """
			export LLM_API_KEY="__TOKEN__"
			codex "$@"
			# If Codex does not pick up the environment variable, restart it:
			# pkill -f codex
			""";

	private static final String CLAUDE_CODE = """
			export ANTHROPIC_BASE_URL="$API_URL"
			export ANTHROPIC_AUTH_TOKEN="$API_TOKEN"
			export ANTHROPIC_MODEL="$API_MODEL"
			export ANTHROPIC_DEFAULT_SONNET_MODEL="$ANTHROPIC_MODEL"
			export ANTHROPIC_DEFAULT_HAIKU_MODEL="$ANTHROPIC_MODEL"
			export ANTHROPIC_DEFAULT_OPUS_MODEL="$ANTHROPIC_MODEL"
			export ANTHROPIC_DEFAULT_FABLE_MODEL="$ANTHROPIC_MODEL"
			export CLAUDE_CODE_SUBAGENT_MODEL="$ANTHROPIC_MODEL"
			export CLAUDE_CODE_DISABLE_NONESSENTIAL_TRAFFIC=1
			export CLAUDE_CODE_DISABLE_NONSTREAMING_FALLBACK=1
			export CLAUDE_CODE_AUTO_COMPACT_WINDOW=400000
			export CLAUDE_CODE_EFFORT_LEVEL=low
			claude "$@"
			""";

	public static Builder builder() {
		return new Builder();
	}

	/**
	 * The OpenAI Chat Completions sample.
	 * @return the script
	 */
	public String chatCompletions() {
		return preamble() + CHAT_COMPLETIONS;
	}

	/**
	 * The OpenAI Responses sample.
	 * @return the script
	 */
	public String responses() {
		return preamble() + RESPONSES;
	}

	/**
	 * The Anthropic Messages sample.
	 * @return the script
	 */
	public String messages() {
		return preamble() + MESSAGES;
	}

	/**
	 * A script that runs Claude Code against the API.
	 * @return the script
	 */
	public String claudeCode() {
		return "#!/bin/bash\nunset ANTHROPIC_API_KEY\n\n" + preamble() + CLAUDE_CODE;
	}

	/**
	 * The Codex configuration file content, with the URL and the model filled in.
	 * @return the config block
	 */
	public String codexConfig() {
		return CODEX_CONFIG.replace("__MODEL__", modelName()).replace("__API_URL__", this.apiUrl);
	}

	/**
	 * The command that starts Codex with the issued token.
	 * @return the command block
	 */
	public String codexCommand() {
		return CODEX_COMMAND.replace("__TOKEN__", this.token);
	}

	private String modelName() {
		return this.models.isEmpty() ? "CHANGEME" : this.models.getFirst();
	}

	private String preamble() {
		List<String> names = this.models.isEmpty() ? List.of("CHANGEME") : this.models;
		StringBuilder preamble = new StringBuilder();
		preamble.append("API_URL=").append(this.apiUrl).append('\n');
		preamble.append("API_TOKEN=").append(this.token).append('\n');
		preamble.append("API_MODEL=").append(names.getFirst()).append('\n');
		for (String model : names.subList(1, names.size())) {
			preamble.append("# API_MODEL=").append(model).append('\n');
		}
		return preamble.append('\n').toString();
	}

	public static final class Builder {

		private @Nullable String apiUrl;

		private @Nullable String token;

		private @Nullable List<String> models;

		private Builder() {
		}

		public Builder apiUrl(String apiUrl) {
			this.apiUrl = apiUrl;
			return this;
		}

		public Builder token(String token) {
			this.token = token;
			return this;
		}

		public Builder models(List<String> models) {
			this.models = models;
			return this;
		}

		public ApiSamples build() {
			return new ApiSamples(Objects.requireNonNull(this.apiUrl, "apiUrl is required"),
					Objects.requireNonNull(this.token, "token is required"),
					List.copyOf(Objects.requireNonNull(this.models, "models is required")));
		}

	}

}
