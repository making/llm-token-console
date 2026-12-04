package am.ik.llmtoken.usage.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import am.ik.llmtoken.token.AudienceResolver;
import am.ik.llmtoken.usage.HourlyWindow;
import am.ik.llmtoken.usage.UsageProperties;
import am.ik.llmtoken.usage.UsageRange;
import jakarta.servlet.http.HttpServletRequest;
import org.jspecify.annotations.Nullable;

import org.springframework.context.annotation.ImportRuntimeHints;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * The read-only pages. Every page reads one route — the logged-in user's audience, the
 * same value that becomes the token's {@code aud} — and no request parameter can change
 * it. A bad range or window falls back to the default instead of failing.
 */
@Controller
@ImportRuntimeHints(UsageRuntimeHints.class)
class UsageController {

	private final UsageView view;

	private final UsageProperties properties;

	private final ClusterStatus status;

	private final AudienceResolver audienceResolver;

	UsageController(UsageView view, UsageProperties properties, ClusterStatus status,
			AudienceResolver audienceResolver) {
		this.view = view;
		this.properties = properties;
		this.status = status;
		this.audienceResolver = audienceResolver;
	}

	/**
	 * The masthead's status chip; it never waits on the cluster (the last outcome is
	 * cached).
	 */
	@GetMapping("/usage/status")
	String status(Model model) {
		model.addAttribute("status", this.status.view());
		return "usage/status";
	}

	@GetMapping("/usage")
	String overview(@RequestParam(defaultValue = "7d") String range,
			@RequestParam(required = false) @Nullable String from, @RequestParam(required = false) @Nullable String to,
			@RequestParam(defaultValue = "daily") String mode, @RequestParam(defaultValue = "24") String hours,
			@RequestParam(required = false) @Nullable String tokens, Authentication authentication,
			HttpServletRequest request, Model model) {
		String route = this.audienceResolver.resolve(authentication);
		TokenKind token = TokenKind.parse(tokens);
		model.addAttribute("refreshUrl", currentUrl(request));
		if (hourly(mode)) {
			HourlyWindow window = HourlyWindow.parse(hours, Instant.now());
			model.addAttribute("view", this.view.hourly(window, route, null, "/usage", token));
			return pageHourly(model, authentication, route, "Usage", "overview", "/usage", window, null,
					"usage/hourly");
		}
		UsageRange parsed = range(range, from, to);
		model.addAttribute("view", this.view.overview(parsed, route, "/usage", token));
		return page(model, authentication, route, "overview", "overview", "Usage", parsed, "/usage");
	}

	@GetMapping("/usage/models")
	String models(@RequestParam(defaultValue = "7d") String range,
			@RequestParam(required = false) @Nullable String from, @RequestParam(required = false) @Nullable String to,
			@RequestParam(name = "model", required = false) @Nullable String modelName,
			@RequestParam(defaultValue = "daily") String mode, @RequestParam(defaultValue = "24") String hours,
			@RequestParam(required = false) @Nullable String tokens, Authentication authentication,
			HttpServletRequest request, Model model) {
		String route = this.audienceResolver.resolve(authentication);
		TokenKind token = TokenKind.parse(tokens);
		model.addAttribute("refreshUrl", currentUrl(request));
		if (hourly(mode)) {
			HourlyWindow window = HourlyWindow.parse(hours, Instant.now());
			if (modelName != null && !modelName.isBlank()) {
				String name = modelName.strip();
				model.addAttribute("view", this.view.hourly(window, route, name, "/usage/models", token));
				return pageHourly(model, authentication, route, name, "models", "/usage/models", window, name,
						"usage/hourly");
			}
			model.addAttribute("view", this.view.hourlyModels(window, route));
			return pageHourly(model, authentication, route, "Models", "models", "/usage/models", window, null,
					"usage/models");
		}
		UsageRange parsed = range(range, from, to);
		if (modelName != null && !modelName.isBlank()) {
			model.addAttribute("view", this.view.model(parsed, route, "/usage/models", modelName.strip(), token));
			return page(model, authentication, route, "models", "model", modelName.strip(), parsed, "/usage/models");
		}
		model.addAttribute("view", this.view.models(parsed, route, "/usage/models"));
		return page(model, authentication, route, "models", "models", "Models", parsed, "/usage/models");
	}

	@GetMapping("/usage/requests")
	String requests(@RequestParam(defaultValue = "7d") String range,
			@RequestParam(required = false) @Nullable String from, @RequestParam(required = false) @Nullable String to,
			@RequestParam(name = "model", required = false) @Nullable String modelName,
			@RequestParam(required = false) @Nullable String outcome, Authentication authentication,
			HttpServletRequest request, Model model) {
		String route = this.audienceResolver.resolve(authentication);
		model.addAttribute("refreshUrl", currentUrl(request));
		UsageRange parsed = range(range, from, to);
		model.addAttribute("view", this.view.requests(parsed, route, "/usage/requests", modelName, outcome));
		return page(model, authentication, route, "requests", "requests", "Recent requests", parsed, "/usage/requests");
	}

	/** This request's own URL, the refresh button's target. */
	private static String currentUrl(HttpServletRequest request) {
		String query = request.getQueryString();
		return request.getRequestURI() + (query == null || query.isEmpty() ? "" : "?" + query);
	}

	private static boolean hourly(String mode) {
		return "hourly".equalsIgnoreCase(mode);
	}

	private static UsageRange range(String range, @Nullable String from, @Nullable String to) {
		return UsageRange.parse(range, from, to, UsageView.today());
	}

	private String page(Model model, Authentication authentication, String route, String nav, String template,
			String title, UsageRange range, String path) {
		this.navigation(model, authentication, route, nav, title, path);
		model.addAttribute("mode", "daily");
		model.addAttribute("dailyMode", true);
		model.addAttribute("hourlyMode", false);
		model.addAttribute("navQuery", range.query());
		model.addAttribute("dailyQuery", range.query());
		model.addAttribute("hourlyQuery", "mode=hourly&hours=24");
		model.addAttribute("hourlyWindows", List.of());
		model.addAttribute("hourlyWindowLabel", "");
		return "usage/" + template;
	}

	private String pageHourly(Model model, Authentication authentication, String route, String title, String nav,
			String path, HourlyWindow window, @Nullable String modelName, String template) {
		this.navigation(model, authentication, route, nav, title, path);
		model.addAttribute("mode", "hourly");
		model.addAttribute("dailyMode", false);
		model.addAttribute("hourlyMode", true);
		model.addAttribute("navQuery", "mode=hourly&hours=" + window.hoursValue());
		model.addAttribute("dailyQuery", "range=7d");
		model.addAttribute("hourlyQuery", "mode=hourly&hours=" + window.hoursValue());
		model.addAttribute("hourlyWindows", windows(window, path, modelName));
		model.addAttribute("hourlyWindowLabel", window.label());
		return template;
	}

	private void navigation(Model model, Authentication authentication, String route, String nav, String title,
			String path) {
		model.addAttribute("usagePage", true);
		model.addAttribute("userName", authentication.getName());
		model.addAttribute("usageRoute", route);
		model.addAttribute("title", title);
		model.addAttribute("path", path);
		// the page's own query has just run: the masthead shows its outcome without
		// waiting for the next status poll
		model.addAttribute("status", this.status.view());
		model.addAttribute("navOverview", nav.equals("overview"));
		model.addAttribute("navModels", nav.equals("models"));
		model.addAttribute("navRequests", nav.equals("requests"));
		model.addAttribute("recentEnabled", this.properties.recentRequests());
		model.addAttribute("navTitle", switch (nav) {
			case "models" -> "Models";
			case "requests" -> "Recent requests";
			default -> "Usage";
		});
	}

	private static List<UsageView.WindowOption> windows(HourlyWindow window, String path, @Nullable String modelName) {
		String filter = modelName == null ? "" : "&model=" + encode(modelName);
		List<UsageView.WindowOption> windows = new ArrayList<>();
		for (int hours : HourlyWindow.PRESETS) {
			String label = hours == 168 ? "7 days" : hours + " hours";
			windows.add(new UsageView.WindowOption(Integer.toString(hours), label,
					path + "?mode=hourly&hours=" + hours + filter, hours == window.hours()));
		}
		return windows;
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8);
	}

}
