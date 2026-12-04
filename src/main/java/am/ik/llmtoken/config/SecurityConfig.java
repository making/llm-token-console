package am.ik.llmtoken.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
		http
		// @formatter:off
			.authorizeHttpRequests(authz -> authz
				.requestMatchers("/login", "/logout", "/error", "/css/**", "/js/**", "/favicon*.svg",
						"/.well-known/**", "/openid/v1/jwks", "/actuator/health/**", "/actuator/info")
					.permitAll()
				.anyRequest().authenticated())
			.oauth2Login(oauth2 -> oauth2.loginPage("/login").defaultSuccessUrl("/token", true))
			.logout(logout -> logout.logoutUrl("/logout")
				.logoutSuccessUrl("/login?logout")
				.deleteCookies("JSESSIONID"))
			.exceptionHandling(exception -> exception
				.defaultAuthenticationEntryPointFor(htmxAuthenticationEntryPoint(),
						new RequestHeaderRequestMatcher("HX-Request", "true")));
		// @formatter:on
		return http.build();
	}

	/**
	 * When a session expires during an htmx request, a plain redirect would swap the
	 * login page into the fragment target. An {@code HX-Redirect} forces a full-page
	 * navigation instead.
	 */
	private static AuthenticationEntryPoint htmxAuthenticationEntryPoint() {
		return (request, response, authException) -> {
			response.setStatus(401);
			response.setHeader("HX-Redirect", "/login");
		};
	}

}
