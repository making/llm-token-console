package am.ik.llmtoken.auth.web;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientProperties;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Renders the login page with one button per configured OIDC provider.
 */
@Controller
public class LoginController {

	private final OAuth2ClientProperties clientProperties;

	public LoginController(OAuth2ClientProperties clientProperties) {
		this.clientProperties = clientProperties;
	}

	@GetMapping("/login")
	public String login(@RequestParam(name = "logout", required = false) String logout,
			@RequestParam(name = "error", required = false) String error, Model model) {
		// Maps, not a record: JMustache reads record accessors reflectively, which a
		// native image cannot do without registering the record for reflection.
		List<Map<String, String>> providers = this.clientProperties.getRegistration()
			.entrySet()
			.stream()
			.map(entry -> Map.of("registrationId", entry.getKey(), "clientName",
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

}
