package am.ik.llmtoken.token;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.Objects;

import am.ik.llmtoken.JwtProperties;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.io.ApplicationResourceLoader;
import org.springframework.boot.ssl.pem.PemContent;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import org.springframework.util.StreamUtils;

/**
 * Signs tokens with the configured RSA key pair and publishes the matching public key for
 * the discovery endpoint. When no key pair is configured, an ephemeral one is generated
 * so that the console runs without any setup.
 */
@Component
public class TokenSigner {

	private static final Logger logger = LoggerFactory.getLogger(TokenSigner.class);

	private static final int KEY_SIZE = 2048;

	private static final ResourceLoader resourceLoader = ApplicationResourceLoader.get();

	private final RSAPrivateKey privateKey;

	private final RSAPublicKey publicKey;

	private final String keyId;

	private final JWSSigner signer;

	private final JWSVerifier verifier;

	public TokenSigner(JwtProperties properties) {
		KeyPair keyPair = loadKeyPair(properties);
		this.privateKey = (RSAPrivateKey) keyPair.getPrivate();
		this.publicKey = (RSAPublicKey) keyPair.getPublic();
		this.keyId = keyId(this.publicKey);
		this.signer = new RSASSASigner(this.privateKey);
		this.verifier = new RSASSAVerifier(this.publicKey);
		verifyKeyPair();
	}

	private static KeyPair loadKeyPair(JwtProperties properties) {
		if (properties.publicKey() == null && properties.privateKey() == null) {
			logger.warn(
					"No token signing key pair is configured. An ephemeral key pair was generated; tokens become invalid when the application restarts. Configure 'llm-token.jwt.public-key' and 'llm-token.jwt.private-key' in production.");
			return generateKeyPair();
		}
		if (properties.publicKey() == null || properties.privateKey() == null) {
			throw new IllegalStateException(
					"'llm-token.jwt.public-key' and 'llm-token.jwt.private-key' must be configured together.");
		}
		RSAPublicKey publicKey = resourceToPublicKey(resourceLoader.getResource(properties.publicKey()));
		RSAPrivateKey privateKey = resourceToPrivateKey(resourceLoader.getResource(properties.privateKey()));
		return new KeyPair(publicKey, privateKey);
	}

	private static KeyPair generateKeyPair() {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
			generator.initialize(KEY_SIZE);
			return generator.generateKeyPair();
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("RSA is not available", e);
		}
	}

	private void verifyKeyPair() {
		JWTClaimsSet claimsSet = new JWTClaimsSet.Builder().subject("key-check").build();
		try {
			if (!sign(claimsSet).verify(this.verifier)) {
				throw new IllegalStateException("The public key and the private key do not form a pair.");
			}
		}
		catch (JOSEException e) {
			throw new IllegalStateException("Failed to verify the token signing key pair", e);
		}
	}

	/**
	 * Sign the given claims.
	 * @param claimsSet the claims to sign
	 * @return the signed JWT
	 */
	public SignedJWT sign(JWTClaimsSet claimsSet) {
		JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).keyID(this.keyId).build();
		SignedJWT signedJWT = new SignedJWT(header, claimsSet);
		try {
			signedJWT.sign(this.signer);
		}
		catch (JOSEException e) {
			throw new IllegalStateException("Failed to sign a token", e);
		}
		return signedJWT;
	}

	/**
	 * The public key as a JWK, published by the JWKS endpoint.
	 * @return the public JWK
	 */
	public RSAKey publicJwk() {
		return new RSAKey.Builder(this.publicKey).keyID(this.keyId).build();
	}

	private static String keyId(RSAPublicKey publicKey) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(publicKey.getEncoded());
			return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
		}
		catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is not available", e);
		}
	}

	static RSAPublicKey resourceToPublicKey(Resource resource) {
		try (InputStream stream = resource.getInputStream()) {
			byte[] content = Base64.getDecoder()
				.decode(StreamUtils.copyToString(stream, StandardCharsets.UTF_8)
					.replace("-----BEGIN PUBLIC KEY-----", "")
					.replace("-----END PUBLIC KEY-----", "")
					.replaceAll("\\s", ""));
			X509EncodedKeySpec spec = new X509EncodedKeySpec(content);
			return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		catch (InvalidKeySpecException | NoSuchAlgorithmException e) {
			throw new IllegalStateException("Failed to read the public key from " + resource, e);
		}
	}

	static RSAPrivateKey resourceToPrivateKey(Resource resource) {
		try (InputStream stream = resource.getInputStream()) {
			PemContent pemContent = Objects.requireNonNull(
					PemContent.of(StreamUtils.copyToString(stream, StandardCharsets.UTF_8)),
					"No PEM content found in " + resource);
			return (RSAPrivateKey) Objects.requireNonNull(pemContent.getPrivateKey(),
					"No private key found in " + resource);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

}
