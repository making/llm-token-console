package am.ik.llmtoken.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	/**
	 * The token exchange is a stateless, bearer-authenticated API. The controller
	 * verifies the external token itself, so the chain only disables the browser
	 * machinery.
	 */
	@Bean
	@Order(1)
	SecurityFilterChain apiSecurityFilterChain(HttpSecurity http) throws Exception {
		http
		// @formatter:off
			.securityMatcher("/api/**")
			.authorizeHttpRequests(authz -> authz.anyRequest().permitAll())
			.csrf(AbstractHttpConfigurer::disable)
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.requestCache(AbstractHttpConfigurer::disable)
			.formLogin(AbstractHttpConfigurer::disable)
			.httpBasic(AbstractHttpConfigurer::disable)
			.oauth2Login(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable);
		// @formatter:on
		return http.build();
	}

	@Bean
	@Order(2)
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
