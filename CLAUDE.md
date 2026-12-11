# CLAUDE.md

The console logs a user in through an OIDC provider, issues a personal JWT for an LLM API, and
publishes the discovery document and JWKS that the API validates the JWT against. Main package is
`am.ik.llmtoken`.

```bash
./mvnw spring-javaformat:apply compile   # Format and compile
./mvnw spring-javaformat:apply test      # Format and run all tests
./mvnw spring-boot:run                   # Start the server (port 8080)
./mvnw -Pnative native:compile           # Build the native executable (GraalVM on JAVA_HOME)
```

## Code standards

Follow the skills `java-code-standards`, `spring-code-standards`, `java-package-structure`,
`java-testing-standards`, and `documentation-standards`. If they are not installed, install them from
https://github.com/making/claude-skills.

## Architecture

- `token` owns signing and issuance (`TokenSigner`, `TokenIssuer`), the per-user audience
  (`AudienceResolver`), the group-based lifetime limit (`TokenValidityPolicy`), and the web UI
  (`token/web/TokenController` for the page and the htmx fragments).
- `TokenValidityPolicy` reads the OIDC groups claim and takes the longest bound among the user's
  configured groups, clamped to `[1, llm-token.max-validity-hours]`. A user with no configured
  group gets a bound of 0 and cannot issue tokens.
- `models/ModelsClient` lists the models an issued token can call by querying `/v1/models` on the
  API host (the token audience, or `llm-token.api.base-url`) with the token as a bearer token. A
  failed call never blocks the token result; the page shows an unavailable message instead.
- `token/ApiSamples` renders the copyable samples (OpenAI Chat Completions, OpenAI Responses,
  Anthropic Messages, Claude Code, Codex) using the same API URL the models call uses. The page renders them with
  `CHANGEME` placeholders; the result and form fragments replace the `#api-samples` section out of
  band (`hx-swap-oob`) to fill in the token and models, or reset them.
- `oidc/web/OidcController` publishes the discovery document and JWKS. It reads the public key from
  `TokenSigner` so the JWKS always matches the key that signs tokens.
- `auth/web/LoginController` renders one login button per configured OIDC registration.
- `exchange` exchanges a trusted external OIDC token (GitHub Actions, GitLab CI, ...) for a
  short-lived LLM token at `POST /api/token-exchange`. Roles mirror Vault JWT auth roles
  (`bound-audiences`, `bound-claims` with `string`/`glob`, `user-claim`, `ttl`, `route`). The
  endpoint is stateless and disabled by default; `SecurityConfig` gives `/api/**` its own chain.
  The external JWKS is fetched lazily and cached per issuer, and `jti` replay is guarded in memory.
- `usage` is the read-only dashboard at `/usage`, `/usage/models` and `/usage/requests`. Its
  `usage/web/UsageController` resolves the route with `token/AudienceResolver` — the same value as
  the issued token's `aud` — and every query pins it (`AND r.route = $3`). No request parameter
  selects a route. A cluster that is down, or not configured, is a rendered state, not an error.
- `usage/UsageQueries` and `GemfireUsageReader` read the two `llm-usage` regions through the
  `gemfire` package: a verbatim copy of sluice's `sluice-gemfire` client (`am.ik.sluice.gemfire`)
  and its protos, with the package renamed and the client's write methods kept. Do not redesign
  it here; fix it upstream.
- The build runs `git-commit-id-maven-plugin` to write `git.properties`, and
  `management.info.git.mode=full` exposes it at `/actuator/info` (public, like the discovery
  endpoints) so the commit behind a running build is visible.
- `config/SecurityConfig` permits the discovery endpoints and requires login for everything else,
  and answers an expired htmx session with `HX-Redirect` instead of swapping the login page into the
  fragment.

## Design decisions

- **Ephemeral keys by default.** When no key pair is configured `TokenSigner` generates one at startup
  and warns. This keeps local runs zero-setup; production must configure PEM files, otherwise tokens
  die at restart.
- **Issuer URI only.** The provider endpoints come from the issuer's discovery document at startup.
  Do not configure `authorization-uri`, `token-uri` or `jwk-set-uri` in `application.properties`:
  Spring Boot applies explicit endpoint values after discovery, so they silently override the
  discovered ones (this is why a stale localhost default took precedence over `issuer-uri`). The
  identity provider must be reachable when the application starts.
- **The console is not an authorization server.** The discovery document advertises the subset a
  resource server needs (`issuer`, `jwks_uri`, signing algorithms, claims). Do not add authorization
  or token endpoints here.
- **CI tokens are exchanged, not issued by an authorization server.** The console validates the
  external token itself and re-signs with its own key, so the LLM API keeps validating one JWKS.
  `bound-audiences` is the intended-recipient check, not an org restriction; the org/repo
  restriction comes from `bound-claims`. Use a dedicated audience so a token minted for another
  service cannot be replayed.
- **Record view models need reflection hints.** JMustache reads record accessors reflectively, so a
  native image needs a `RuntimeHintsRegistrar` for them (`LoginController.OidcProviderHints`). Without
  it the login page fails with `No method or field with name 'registrationId'`.
- **Static resources are fingerprinted.** Templates must reference CSS/JS through the `{{#src}}`
  lambda (`MustacheConfig`), never with a bare path. The build minifies `static/js/*.js` into
  `app.min.js` with the Closure Compiler; `vendor/` is excluded because htmx 4 uses private class
  fields the compiler cannot parse.

## Testing

`GemfireClusterTest` runs the copied GemFire client against an in-process service and locator;
`GemfireUsageReaderTest` pins the OQL and its positional parameters (the route always among them);
`UsageControllerTest` renders the pages through the controller and checks that `?route=` cannot
change what is queried.

`BrowserE2ETest` drives the built UI with Playwright and a mock OIDC provider
(`mockoidc/MockOidcServer`, JDK `HttpServer`, runtime-generated RSA key). It verifies the whole chain:
login, token generation, discovery, JWKS, and signature validation. `TokenIssuerTest` covers claim
values and validity bounds. Keep the mock provider self-contained; do not add a mock server library.
