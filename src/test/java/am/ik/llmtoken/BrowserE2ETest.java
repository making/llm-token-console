package am.ik.llmtoken;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

		this.page.getByRole(AriaRole.LINK, new Page.GetByRoleOptions().setName("Log in with Mock OIDC")).click();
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

		Map<String, Object> metadata = JSONObjectUtils.parse(fetch("/.well-known/openid-configuration"));
		assertThat(metadata).containsEntry("issuer", baseUrl);
		assertThat(metadata).containsEntry("jwks_uri", baseUrl + "/openid/v1/jwks");

		JWKSet jwks = JWKSet.parse(fetch("/openid/v1/jwks"));
		RSAKey key = (RSAKey) jwks.getKeyByKeyId(jwt.getHeader().getKeyID());
		assertThat(key).isNotNull();
		assertThat(jwt.verify(new RSASSAVerifier(key.toRSAPublicKey()))).isTrue();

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

	private String fetch(String path) {
		return Objects.requireNonNull(restClientBuilder.baseUrl("http://localhost:" + this.port)
			.build()
			.get()
			.uri(path)
			.retrieve()
			.body(String.class));
	}

}
