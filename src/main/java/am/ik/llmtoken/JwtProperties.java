package am.ik.llmtoken;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Locations of the RSA key pair used to sign tokens. When both locations are unset an
 * ephemeral key pair is generated at startup, which keeps tokens valid only until the
 * next restart.
 *
 * @param publicKey the location of the public key in PEM format
 * @param privateKey the location of the private key in PEM format
 */
@ConfigurationProperties(prefix = "llm-token.jwt")
public record JwtProperties(@Nullable String publicKey, @Nullable String privateKey) {
}
