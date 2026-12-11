package am.ik.llmtoken.mockoidc;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.util.Base64;
import java.util.Base64.Encoder;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.BiFunction;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

/**
 * Minimal OIDC provider backed by the JDK {@link HttpServer} for browser E2E tests. It
 * implements enough of the authorization code flow for Spring Security's
 * {@code oauth2Login}: discovery, authorization (an immediate consent redirect), token
 * (issuing an RS256-signed id token) and JWKS.
 */
public class MockOidcServer implements AutoCloseable {

	private static final Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

	private final HttpServer server;

	private final int port;

	private final String clientId;

	private final RSAPrivateKey privateKey;

	private final String keyId;

	private String subject = "user@example.com";

	private String email = "user@example.com";

	private String preferredUsername = "making";

	private volatile @Nullable List<String> groups;

	private volatile @Nullable String nonce;

	public MockOidcServer(int port, String clientId) {
		try {
			this.server = HttpServer.create(new InetSocketAddress(port), 0);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		this.port = this.server.getAddress().getPort();
		this.clientId = clientId;
		KeyPair keyPair = generateKeyPair();
		this.privateKey = (RSAPrivateKey) keyPair.getPrivate();
		this.keyId = keyId(this.privateKey);
		this.server.createContext("/.well-known/openid-configuration", exchange -> json(exchange, discovery()));
		this.server.createContext("/oauth2/jwks", exchange -> json(exchange, jwks()));
		this.server.createContext("/oauth2/authorize", this::authorize);
		this.server.createContext("/oauth2/token", this::token);
		this.server.setExecutor(Executors.newSingleThreadExecutor());
	}

	public void run() {
		this.server.start();
	}

	@Override
	public void close() {
		this.server.stop(0);
	}

	public int port() {
		return this.port;
	}

	public String issuer() {
		return "http://127.0.0.1:" + this.port;
	}

	public MockOidcServer subject(String subject) {
		this.subject = subject;
		return this;
	}

	public MockOidcServer email(String email) {
		this.email = email;
		return this;
	}

	public MockOidcServer preferredUsername(String preferredUsername) {
		this.preferredUsername = preferredUsername;
		return this;
	}

	/**
	 * Sets the group memberships carried by the {@code groups} claim of the next login.
	 */
	public MockOidcServer groups(List<String> groups) {
		this.groups = groups;
		return this;
	}

	/**
	 * Mints an RS256-signed JWT with the given claims, using the same key as the JWKS.
	 * @param claims the claims to sign
	 * @return the serialized JWT
	 */
	public String mintToken(Map<String, Object> claims) {
		return idToken(claims);
	}

	private String discovery() {
		Map<String, Object> claims = new LinkedHashMap<>();
		claims.put("issuer", issuer());
		claims.put("authorization_endpoint", issuer() + "/oauth2/authorize");
		claims.put("token_endpoint", issuer() + "/oauth2/token");
		claims.put("jwks_uri", issuer() + "/oauth2/jwks");
		claims.put("response_types_supported", List.of("code"));
		claims.put("subject_types_supported", List.of("public"));
		claims.put("id_token_signing_alg_values_supported", List.of("RS256"));
		claims.put("scopes_supported", List.of("openid", "email", "profile"));
		claims.put("token_endpoint_auth_methods_supported", List.of("client_secret_basic"));
		return toJson(claims);
	}

	private String jwks() {
		RSAPrivateCrtKey crtKey = (RSAPrivateCrtKey) this.privateKey;
		String n = URL_ENCODER.encodeToString(toUnsignedByteArray(crtKey.getModulus()));
		String e = URL_ENCODER.encodeToString(toUnsignedByteArray(crtKey.getPublicExponent()));
		return toJson(Map.of("keys",
				List.of(Map.of("kty", "RSA", "kid", this.keyId, "alg", "RS256", "use", "sig", "n", n, "e", e))));
	}

	private void authorize(HttpExchange exchange) throws IOException {
		Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
		String redirectUri = query.get("redirect_uri");
		String state = query.getOrDefault("state", "");
		this.nonce = query.get("nonce");
		exchange.getResponseHeaders().set("Location", redirectUri + "?code=mock-code&state=" + state);
		exchange.sendResponseHeaders(302, -1);
	}

	private void token(HttpExchange exchange) throws IOException {
		Map<String, Object> claims = new LinkedHashMap<>();
		claims.put("iss", issuer());
		claims.put("sub", this.subject);
		claims.put("aud", List.of(this.clientId));
		claims.put("email", this.email);
		claims.put("preferred_username", this.preferredUsername);
		if (this.groups != null) {
			claims.put("groups", this.groups);
		}
		if (this.nonce != null) {
			claims.put("nonce", this.nonce);
		}
		long now = System.currentTimeMillis() / 1000;
		claims.put("iat", now);
		claims.put("exp", now + 300);
		Map<String, Object> response = new LinkedHashMap<>();
		response.put("access_token", "mock-access-token");
		response.put("token_type", "Bearer");
		response.put("expires_in", 300);
		response.put("id_token", idToken(claims));
		json(exchange, toJson(response));
	}

	private String idToken(Map<String, Object> claims) {
		String header = URL_ENCODER.encodeToString(
				toJson(Map.of("alg", "RS256", "kid", this.keyId, "typ", "JWT")).getBytes(StandardCharsets.UTF_8));
		String payload = URL_ENCODER.encodeToString(toJson(claims).getBytes(StandardCharsets.UTF_8));
		String signingInput = header + "." + payload;
		try {
			Signature signature = Signature.getInstance("SHA256withRSA");
			signature.initSign(this.privateKey);
			signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
			return signingInput + "." + URL_ENCODER.encodeToString(signature.sign());
		}
		catch (Exception e) {
			throw new IllegalStateException("Failed to sign the id token", e);
		}
	}

	private static KeyPair generateKeyPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(2048);
			return generator.generateKeyPair();
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("RSA is not available", e);
		}
	}

	private static void json(HttpExchange exchange, String body) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", "application/json");
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.sendResponseHeaders(200, bytes.length);
		try (OutputStream os = exchange.getResponseBody()) {
			os.write(bytes);
		}
	}

	private static Map<String, String> parseQuery(@Nullable String query) {
		Map<String, String> params = new LinkedHashMap<>();
		if (query != null && !query.isEmpty()) {
			for (String pair : query.split("&")) {
				String[] keyValue = pair.split("=", 2);
				if (keyValue.length == 2) {
					params.put(keyValue[0], keyValue[1]);
				}
			}
		}
		return params;
	}

	private static String toJson(Map<String, Object> map) {
		BiFunction<String, Object, String> entry = (key, value) -> quote(key) + ":" + toJsonValue(value);
		StringBuilder builder = new StringBuilder("{");
		builder.append(map.entrySet()
			.stream()
			.map(e -> entry.apply(e.getKey(), e.getValue()))
			.reduce((a, b) -> a + "," + b)
			.orElse(""));
		return builder.append("}").toString();
	}

	private static String toJsonValue(Object value) {
		if (value instanceof String string) {
			return quote(string);
		}
		if (value instanceof Map<?, ?> map) {
			StringBuilder builder = new StringBuilder("{");
			builder.append(map.entrySet()
				.stream()
				.map(e -> quote(String.valueOf(e.getKey())) + ":" + toJsonValue(e.getValue()))
				.reduce((a, b) -> a + "," + b)
				.orElse(""));
			return builder.append("}").toString();
		}
		if (value instanceof List<?> list) {
			StringBuilder builder = new StringBuilder("[");
			builder.append(list.stream().map(MockOidcServer::toJsonValue).reduce((a, b) -> a + "," + b).orElse(""));
			return builder.append("]").toString();
		}
		return String.valueOf(value);
	}

	private static String quote(String value) {
		return "\"" + value + "\"";
	}

	private static String keyId(RSAPrivateKey privateKey) {
		try {
			byte[] modulus = toUnsignedByteArray(privateKey.getModulus());
			return URL_ENCODER.encodeToString(MessageDigest.getInstance("SHA-256").digest(modulus));
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is not available", e);
		}
	}

	private static byte[] toUnsignedByteArray(BigInteger value) {
		byte[] bytes = value.toByteArray();
		if (bytes.length > 1 && bytes[0] == 0) {
			byte[] trimmed = new byte[bytes.length - 1];
			System.arraycopy(bytes, 1, trimmed, 0, trimmed.length);
			return trimmed;
		}
		return bytes;
	}

}
