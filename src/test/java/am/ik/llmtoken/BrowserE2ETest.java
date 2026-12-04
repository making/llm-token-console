package am.ik.llmtoken;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

import am.ik.llmtoken.mockoidc.MockOidcServer;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.AriaRole;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.util.JSONObjectUtils;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

import static com.microsoft.playwright.assertions.PlaywrightAssertions.assertThat;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drives the whole flow in a browser: OIDC login through a mock provider, token
 * generation from the htmx form, and verification of the issued token against the
 * published discovery document and JWKS.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BrowserE2ETest {

	static final String CLIENT_ID = "llm-token-console";

	static final MockOidcServer MOCK_OIDC_SERVER = new MockOidcServer(0, CLIENT_ID);

	static {
		MOCK_OIDC_SERVER.run();
	}

	static final MockModelsServer MOCK_MODELS_SERVER = new MockModelsServer();

	static Playwright playwright;

	static Browser browser;

	@LocalServerPort
	int port;

	@Autowired
	RestClient.Builder restClientBuilder;

	@Autowired
	GroupValidityProperties groupValidityProperties;

	BrowserContext context;

	Page page;

	@DynamicPropertySource
	static void registerProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.security.oauth2.client.registration.oidc.provider", () -> "oidc");
		registry.add("spring.security.oauth2.client.registration.oidc.client-id", () -> CLIENT_ID);
		registry.add("spring.security.oauth2.client.registration.oidc.client-secret", () -> "mock-secret");
		registry.add("spring.security.oauth2.client.registration.oidc.client-name", () -> "Mock OIDC");
		registry.add("spring.security.oauth2.client.registration.oidc.scope", () -> "openid,email");
		registry.add("spring.security.oauth2.client.provider.oidc.issuer-uri", MOCK_OIDC_SERVER::issuer);
		registry.add("spring.security.oauth2.client.provider.oidc.user-name-attribute", () -> "email");
		registry.add("llm-token.groups.max-validity.viewers", () -> "2h");
		registry.add("llm-token.audience.suffix", () -> ".llm.example.com");
		registry.add("llm-token.api.base-url", MOCK_MODELS_SERVER::baseUrl);
	}

	@BeforeAll
	static void launchBrowser() {
		playwright = Playwright
			.create(new Playwright.CreateOptions().setEnv(Map.of("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD", "1")));
		browser = playwright.chromium().launch();
	}

	@AfterAll
	static void closeBrowser() {
		if (browser != null) {
			browser.close();
		}
		if (playwright != null) {
			playwright.close();
		}
	}

	@BeforeEach
	void openPage() {
		this.context = browser.newContext();
		this.page = this.context.newPage();
		this.page.setDefaultTimeout(15_000);
	}

	@AfterEach
	void closePage() {
		this.context.close();
	}

	@Test
	void issuesATokenThatTheResourceServerCanVerify() throws Exception {
		MOCK_OIDC_SERVER.groups(List.of("viewers"));
		// The shipped group bounds are bound from application.properties, including the
		// escaped colon in the group names
		assertThat(this.groupValidityProperties.maxValidity()).containsEntry("maki-llm:trial", Duration.ofHours(1))
			.containsEntry("maki-llm:bronze", Duration.ofDays(2))
			.containsEntry("maki-llm:silver", Duration.ofDays(14))
			.containsEntry("maki-llm:gold", Duration.ofDays(30))
			.containsEntry("maki-llm:platinum", Duration.ofDays(365))
			.containsEntry("viewers", Duration.ofHours(2));
		String baseUrl = "http://localhost:" + this.port;
		this.page.navigate(baseUrl + "/");
		assertThat(this.page).hasURL(Pattern.compile("/login$"));
		// the favicon carries its content hash, so a new one is never served stale
		String favicon = Objects.requireNonNull(this.page.locator("link[rel=icon]").getAttribute("href"));
		assertThat(favicon).matches("/favicon-[0-9a-f]+\\.svg");
		// the hashed URL stays public, as the plain one was
		assertThat(fetch(favicon)).contains("<svg");

		this.page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Log in with Mock OIDC")).click();
		assertThat(this.page).hasURL(baseUrl + "/token");
		// The console has no welcome page, so the root URL is the token page
		this.page.navigate(baseUrl + "/");
		assertThat(this.page).hasURL(baseUrl + "/token");
		assertThat(this.page.locator("header").getByText("user@example.com")).isVisible();
		// The audience is the preferred_username claim plus the configured suffix
		assertThat(this.page.locator(".lede")).containsText("making.llm.example.com");

		// The groups claim is listed and the viewers group caps the token lifetime at 2
		// hours
		assertThat(this.page.locator(".user-groups")).containsText("viewers");
		assertThat(this.page.locator(".group-limit")).containsText("viewers");
		assertThat(this.page.locator(".group-limit")).containsText("longest token you can issue is 2 hours");
		assertThat(this.page.locator("select[name=unit]")).hasValue("hours");

		// The samples are visible before a token exists; the unknown values are
		// placeholders
		String placeholderSample = this.page.locator("#api-sample-chat-panel code").innerText();
		assertThat(placeholderSample).contains("API_URL=" + MOCK_MODELS_SERVER.baseUrl());
		assertThat(placeholderSample).contains("API_TOKEN=CHANGEME");
		assertThat(placeholderSample).contains("API_MODEL=CHANGEME");
		assertThat(placeholderSample).contains("\"reasoning_effort\": \"low\"");

		// One day is above the cap and is rejected. Wait for the alert in the swapped
		// fragment; the hint above contains the same sentence.
		this.page.locator("select[name=unit]").selectOption("days");
		this.page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Issue token")).click();
		assertThat(this.page.locator(".alert")).containsText("The token lifetime is limited to at most 2 hours.");

		this.page.locator("select[name=unit]").selectOption("hours");
		this.page.locator("input[name=duration]").fill("2");
		this.page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Issue token")).click();
		assertThat(this.page.getByText("Token issued")).isVisible();

		String token = this.page.locator(".token").innerText();
		SignedJWT jwt = SignedJWT.parse(token);
		JWTClaimsSet claims = jwt.getJWTClaimsSet();
		assertThat(claims.getSubject()).isEqualTo("user@example.com");
		assertThat(claims.getAudience()).containsExactly("making.llm.example.com");
		assertThat(claims.getStringClaim("scope")).isEqualTo("llm:invoke");
		assertThat(Duration.between(claims.getIssueTime().toInstant(), claims.getExpirationTime().toInstant()))
			.isEqualTo(Duration.ofHours(2));

		// The result panel lists the models the LLM API reports for the issued token
		assertThat(this.page.locator(".model-list")).containsText("deepseek-v4.1-flash");
		assertThat(this.page.locator(".model-list")).containsText("deepseek-v4.1-flash-weightless");
		assertThat(MOCK_MODELS_SERVER.authorization()).isEqualTo("Bearer " + token);

		// The curl samples carry the API URL, the token and the first model; the other
		// models are commented out for switching
		String sample = this.page.locator("#api-sample-chat-panel code").innerText();
		assertThat(sample).contains("API_URL=" + MOCK_MODELS_SERVER.baseUrl());
		assertThat(sample).contains("API_TOKEN=" + token);
		assertThat(sample).contains("API_MODEL=deepseek-v4.1-flash\n# API_MODEL=deepseek-v4.1-flash-weightless");
		assertThat(sample).contains("/v1/chat/completions");
		assertThat(this.page.locator("#api-sample-chat-panel .copy-button").getAttribute("data-copy"))
			.isEqualTo(sample);
		this.page.locator(".tab-list label[for=api-sample-messages]").click();
		assertThat(this.page.locator("#api-sample-chat-panel")).isHidden();
		assertThat(this.page.locator("#api-sample-messages-panel code")).containsText("/v1/messages");
		assertThat(this.page.locator("#api-sample-messages-panel code")).containsText("\"effort\": \"low\"");
		this.page.locator(".tab-list label[for=api-sample-claude]").click();
		assertThat(this.page.locator("#api-sample-claude-panel code")).containsText("unset ANTHROPIC_API_KEY");
		assertThat(this.page.locator("#api-sample-claude-panel code")).containsText("ANTHROPIC_BASE_URL=\"$API_URL\"");
		assertThat(this.page.locator("#api-sample-claude-panel code")).containsText("CLAUDE_CODE_EFFORT_LEVEL=low");

		// An unreachable LLM API does not cost the user the token
		MOCK_MODELS_SERVER.available(false);
		this.page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Issue another token")).click();
		assertThat(this.page.locator("input[name=duration]")).hasValue("1");
		assertThat(this.page.locator("#api-sample-chat-panel code")).containsText("API_TOKEN=CHANGEME");
		this.page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Issue token")).click();
		assertThat(this.page.getByText("Token issued")).isVisible();
		assertThat(this.page.locator(".models-note"))
			.containsText("The LLM API is currently unavailable. Please try again in a moment.");
		assertThat(this.page.locator("#api-sample-chat-panel code")).containsText("API_MODEL=CHANGEME");
		MOCK_MODELS_SERVER.available(true);

		Map<String, Object> metadata = JSONObjectUtils.parse(fetch("/.well-known/openid-configuration"));
		assertThat(metadata).containsEntry("issuer", baseUrl);
		assertThat(metadata).containsEntry("jwks_uri", baseUrl + "/openid/v1/jwks");

		// The build embeds git.properties, which /actuator/info reports in full
		Map<String, Object> info = JSONObjectUtils.parse(fetch("/actuator/info"));
		Map<String, Object> git = JSONObjectUtils.getJSONObject(info, "git");
		assertThat(git).containsKeys("branch", "commit", "dirty");
		assertThat(JSONObjectUtils.getJSONObject(git, "commit")).containsKeys("id", "time", "user");

		JWKSet jwks = JWKSet.parse(fetch("/openid/v1/jwks"));
		RSAKey key = (RSAKey) jwks.getKeyByKeyId(jwt.getHeader().getKeyID());
		assertThat(key).isNotNull();
		assertThat(jwt.verify(new RSASSAVerifier(key.toRSAPublicKey()))).isTrue();

		// The usage dashboard reads the audience route; with no cluster configured it
		// says so instead of failing
		this.page.navigate(baseUrl + "/usage");
		assertThat(this.page.locator(".usage-audience")).containsText("making.llm.example.com");
		assertThat(this.page.locator(".state--fault")).containsText("The usage cluster is not configured.");
		this.page.navigate(baseUrl + "/token");

		this.page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Log out")).click();
		assertThat(this.page).hasURL(Pattern.compile("/login"));
		assertThat(this.page.getByText("You have been logged out.")).isVisible();

		// A user in no configured group cannot issue tokens
		MOCK_OIDC_SERVER.groups(List.of("unmapped-group"));
		this.page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Log in with Mock OIDC")).click();
		assertThat(this.page).hasURL(baseUrl + "/token");
		assertThat(this.page.locator(".group-limit")).containsText("This account cannot issue tokens");
		assertThat(this.page.getByRole(AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Issue token")))
			.isDisabled();
	}

	/**
	 * Minimal LLM API that serves {@code /v1/models} and can be switched to an error
	 * response.
	 */
	static class MockModelsServer {

		private final HttpServer server;

		private volatile boolean available = true;

		private volatile @Nullable String authorization;

		MockModelsServer() {
			try {
				this.server = HttpServer.create(new InetSocketAddress(0), 0);
			}
			catch (IOException e) {
				throw new UncheckedIOException(e);
			}
			this.server.createContext("/v1/models", this::handle);
			this.server.setExecutor(Executors.newSingleThreadExecutor());
			this.server.start();
		}

		String baseUrl() {
			return "http://localhost:" + this.server.getAddress().getPort();
		}

		void available(boolean available) {
			this.available = available;
		}

		@Nullable String authorization() {
			return this.authorization;
		}

		private void handle(HttpExchange exchange) throws IOException {
			this.authorization = exchange.getRequestHeaders().getFirst("Authorization");
			if (!this.available) {
				exchange.sendResponseHeaders(503, -1);
				exchange.close();
				return;
			}
			byte[] body = """
					{"object":"list","data":[{"id":"deepseek-v4.1-flash"},{"id":"deepseek-v4.1-flash-weightless"}]}"""
				.getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		}

	}

	private String fetch(String path) {
		return Objects.requireNonNull(restClientBuilder.baseUrl("http://localhost:" + this.port)
			.build()
			.get()
			.uri(path)
			.retrieve()
			.body(String.class));
	}

}
