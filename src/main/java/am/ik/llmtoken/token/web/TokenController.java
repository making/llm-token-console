package am.ik.llmtoken.token.web;

import java.text.ParseException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import am.ik.llmtoken.LlmTokenProperties;
import am.ik.llmtoken.models.ModelsClient;
import am.ik.llmtoken.token.ApiSamples;
import am.ik.llmtoken.token.AudienceResolver;
import am.ik.llmtoken.token.TokenIssuer;
import am.ik.llmtoken.token.TokenIssuer.TokenRequest;
import am.ik.llmtoken.token.TokenValidityPolicy;
import am.ik.llmtoken.token.TokenValidityPolicy.ValidityLimit;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * Serves the token generation page and the htmx fragments that generate a token from the
 * web UI.
 */
@Controller
public class TokenController {

	private static final String NOT_ELIGIBLE_MESSAGE = "You are not a member of a group that can issue tokens.";

	private static final String CHANGEME = "CHANGEME";

	private final TokenIssuer tokenIssuer;

	private final TokenValidityPolicy validityPolicy;

	private final AudienceResolver audienceResolver;

	private final LlmTokenProperties properties;

	private final ModelsClient modelsClient;

	public TokenController(TokenIssuer tokenIssuer, TokenValidityPolicy validityPolicy,
			AudienceResolver audienceResolver, LlmTokenProperties properties, ModelsClient modelsClient) {
		this.tokenIssuer = tokenIssuer;
		this.validityPolicy = validityPolicy;
		this.audienceResolver = audienceResolver;
		this.properties = properties;
		this.modelsClient = modelsClient;
	}

	/**
	 * The console has no welcome page; the root URL is the token page.
	 */
	@GetMapping("/")
	public String index() {
		return "redirect:/token";
	}

	@GetMapping("/token")
	public String page(Authentication authentication, Model model) {
		String audience = this.audienceResolver.resolve(authentication);
		addPageModel(model, authentication, audience);
		addSamples(model, samplesFor(audience, CHANGEME, List.of()));
		addDefaultDuration(model, 1, "hours");
		model.addAttribute("hasError", false);
		return "pages/token";
	}

	/**
	 * Fragment: a fresh token form, used by "Generate Another Token" to reset the flow.
	 */
	@GetMapping("/app/token/form")
	public String form(Authentication authentication, Model model) {
		addFormModel(model, authentication);
		addDefaultDuration(model, 1, "hours");
		model.addAttribute("hasError", false);
		resetSamples(model, authentication);
		return "fragments/token-form";
	}

	/**
	 * Fragment: generate a token from the web UI form. Returns the token result panel on
	 * success, or the form with a validation error and status 422.
	 */
	@PostMapping("/app/token")
	public Object generate(@RequestParam(name = "duration", defaultValue = "1") long duration,
			@RequestParam(name = "unit", defaultValue = "days") String unit, Authentication authentication,
			UriComponentsBuilder builder, Model model) {
		if (duration <= 0) {
			return formWithError(model, authentication, "Enter a duration of at least 1.", duration, unit);
		}
		if (duration > this.properties.maxValidityHours()) {
			return formWithError(model, authentication,
					"Enter a duration of at most %d.".formatted(this.properties.maxValidityHours()), duration, unit);
		}
		Duration validity = switch (unit) {
			case "hours" -> Duration.ofHours(duration);
			case "days" -> Duration.ofDays(duration);
			default -> null;
		};
		if (validity == null) {
			return formWithError(model, authentication, "Choose a valid time unit.", duration, unit);
		}
		ValidityLimit limit = this.validityPolicy.limitFor(authentication);
		if (limit.maxHours() == 0) {
			return formWithError(model, authentication, NOT_ELIGIBLE_MESSAGE, duration, unit);
		}
		if (validity.compareTo(Duration.ofHours(limit.maxHours())) > 0) {
			return formWithError(model, authentication,
					"The token lifetime is limited to at most %s.".formatted(formatHours(limit.maxHours())), duration,
					unit);
		}
		String token;
		String audience = this.audienceResolver.resolve(authentication);
		try {
			token = this.tokenIssuer.issue(TokenRequest.builder()
				.issuer(this.properties.issuerOr(builder.replacePath("").build().toString()))
				.subject(authentication.getName())
				.audience(audience)
				.validity(validity)
				.build());
		}
		catch (IllegalArgumentException e) {
			return formWithError(model, authentication,
					Objects.requireNonNullElse(e.getMessage(), "Invalid token settings."), duration, unit);
		}
		addTokenModel(model, token);
		addModels(model, audience, token);
		return "fragments/token-result";
	}

	private void addModels(Model model, String audience, String token) {
		Optional<List<String>> models = this.modelsClient.listModels(audience, token);
		model.addAttribute("modelsUnavailable", models.isEmpty());
		model.addAttribute("modelsEmpty", models.filter(List::isEmpty).isPresent());
		model.addAttribute("models", models.orElse(List.of()));
		addSamples(model, samplesFor(audience, token, models.orElse(List.of())));
		model.addAttribute("samplesOutOfBand", true);
	}

	private ApiSamples samplesFor(String audience, String token, List<String> models) {
		String apiUrl = this.modelsClient.baseUrl(audience).orElse("https://" + audience);
		return ApiSamples.builder().apiUrl(apiUrl).token(token).models(models).build();
	}

	private void addSamples(Model model, ApiSamples samples) {
		model.addAttribute("sampleChatCompletions", samples.chatCompletions());
		model.addAttribute("sampleResponses", samples.responses());
		model.addAttribute("sampleMessages", samples.messages());
		model.addAttribute("sampleClaudeCode", samples.claudeCode());
		model.addAttribute("sampleCodexConfig", samples.codexConfig());
		model.addAttribute("sampleCodexCommand", samples.codexCommand());
	}

	private void resetSamples(Model model, Authentication authentication) {
		String audience = this.audienceResolver.resolve(authentication);
		addSamples(model, samplesFor(audience, CHANGEME, List.of()));
		model.addAttribute("samplesOutOfBand", true);
	}

	private void addTokenModel(Model model, String token) {
		try {
			JWTClaimsSet claims = SignedJWT.parse(token).getJWTClaimsSet();
			String[] segments = token.split("\\.", 3);
			model.addAttribute("token", token);
			model.addAttribute("tokenHeader", segments.length > 0 ? segments[0] : "");
			model.addAttribute("tokenPayload", segments.length > 1 ? segments[1] : "");
			model.addAttribute("tokenSignature", segments.length > 2 ? segments[2] : "");
			model.addAttribute("subject", claims.getSubject());
			model.addAttribute("audience", String.join(", ", claims.getAudience()));
			model.addAttribute("scope", claims.getStringClaim("scope"));
			model.addAttribute("issuedAt", claims.getIssueTime().toInstant().toString());
			model.addAttribute("expiresAt", claims.getExpirationTime().toInstant().toString());
			model.addAttribute("tokenId", claims.getJWTID());
		}
		catch (ParseException e) {
			throw new IllegalStateException("Failed to parse the issued token", e);
		}
	}

	private ModelAndView formWithError(Model model, Authentication authentication, String message, long duration,
			String unit) {
		addFormModel(model, authentication);
		addDefaultDuration(model, duration, unit);
		resetSamples(model, authentication);
		model.addAttribute("error", message);
		model.addAttribute("hasError", true);
		ModelAndView modelAndView = new ModelAndView("fragments/token-form");
		modelAndView.setStatus(HttpStatus.UNPROCESSABLE_ENTITY);
		return modelAndView;
	}

	private void addDefaultDuration(Model model, long duration, String unit) {
		model.addAttribute("defaultDuration", duration);
		model.addAttribute("hoursSelected", "hours".equals(unit));
		model.addAttribute("daysSelected", "days".equals(unit));
	}

	private void addFormModel(Model model, Authentication authentication) {
		ValidityLimit limit = this.validityPolicy.limitFor(authentication);
		model.addAttribute("maxValidityHours", limit.maxHours());
		model.addAttribute("maxValidityLabel", formatHours(limit.maxHours()));
		model.addAttribute("canIssue", limit.maxHours() > 0);
		model.addAttribute("limitedByGroups", !limit.limitingGroups().isEmpty());
		model.addAttribute("groupNames", String.join(", ", limit.limitingGroups()));
	}

	private void addPageModel(Model model, Authentication authentication, String audience) {
		addFormModel(model, authentication);
		Set<String> groups = this.validityPolicy.groupsOf(authentication);
		model.addAttribute("title", "LLM API Access Token");
		model.addAttribute("userName", authentication.getName());
		model.addAttribute("audience", audience);
		model.addAttribute("hasGroups", !groups.isEmpty());
		model.addAttribute("groups", List.copyOf(groups));
	}

	private static String formatHours(long hours) {
		return hours == 1 ? "1 hour" : "%d hours".formatted(hours);
	}

}
