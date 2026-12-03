package am.ik.llmtoken.auth.web;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientProperties;
import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Renders the login page with one button per configured OIDC provider.
 */
@Controller
@ImportRuntimeHints(LoginController.OidcProviderHints.class)
public class LoginController {

	private final OAuth2ClientProperties clientProperties;

	public LoginController(OAuth2ClientProperties clientProperties) {
		this.clientProperties = clientProperties;
	}

	@GetMapping("/login")
	public String login(@RequestParam(name = "logout", required = false) String logout,
			@RequestParam(name = "error", required = false) String error, Model model) {
		List<OidcProvider> providers = this.clientProperties.getRegistration()
			.entrySet()
			.stream()
			.map(entry -> new OidcProvider(entry.getKey(),
					Objects.requireNonNullElseGet(entry.getValue().getClientName(),
							() -> toClientName(entry.getKey()))))
			.toList();
		model.addAttribute("title", "Log in");
		model.addAttribute("providers", providers);
		model.addAttribute("loggedOut", logout != null);
		model.addAttribute("loginFailed", error != null);
		return "pages/login";
	}

	private static String toClientName(String registrationId) {
		return Arrays.stream(registrationId.split("-")).map(StringUtils::capitalize).collect(Collectors.joining(" "));
	}

	/**
	 * One login button on the login page.
	 */
	record OidcProvider(String registrationId, String clientName) {
	}

	/**
	 * JMustache reads the accessors of the provider records reflectively, which a native
	 * image cannot do unless the methods are registered.
	 */
	static class OidcProviderHints implements RuntimeHintsRegistrar {

		@Override
		public void registerHints(RuntimeHints hints, @Nullable ClassLoader classLoader) {
			hints.reflection().registerType(OidcProvider.class, MemberCategory.INVOKE_PUBLIC_METHODS);
		}

	}

}
