# llm-token-console

A small web console that authenticates a user through an OIDC provider and issues a personal JWT for an
LLM API. The same application publishes the OIDC discovery document and JWKS that the LLM API uses to
validate those tokens.

## When to use it

Use this console when:

- the LLM API accepts bearer JWTs and validates them against a JWKS, and
- users should issue their own short-lived tokens after logging in through your identity provider, and
- you do not want to run a full OAuth 2.0 authorization server.

The console is not an authorization server. It does not implement the authorization or token endpoints
that OAuth 2.0 clients expect; it only issues tokens for users who have already logged in through the
configured OIDC provider.

## How it works

1. The user opens the console and logs in through the configured OIDC provider.
2. The user chooses a token lifetime and submits the form (htmx partial update).
3. The console signs an RS256 JWT with its private key.
4. The console calls the LLM API's `/v1/models` with the new token, lists the models it can call, and
   shows copyable curl samples for the OpenAI and Anthropic APIs.
5. The LLM API reads `/.well-known/openid-configuration`, fetches `jwks_uri`, and verifies the token
   signature and claims.

## Token claims

| Claim | Value |
|---|---|
| `iss` | Base URL of this console |
| `sub` | User name from the OIDC id token (`email` by default) |
| `aud` | User name from `llm-token.audience.username-claim` plus `llm-token.audience.suffix` |
| `iat` | Issue time |
| `exp` | Issue time plus the selected lifetime |
| `jti` | Random token ID |
| `scope` | `llm:invoke` |

### Audience

The audience is derived from the logged-in user:

```properties
llm-token.audience.username-claim=preferred_username
llm-token.audience.suffix=.llm.example.com
```

With `preferred_username=making` the audience is `making.llm.example.com`. When the claim is
absent, the value of `Authentication#getName()` is used instead. An empty suffix issues the user
name as the audience.

> **The claim used for the audience must be immutable and unique per principal at the identity
> provider.** The audience is both the token's `aud` and the usage-dashboard route, so a user who
> can edit the claim (or whose claim collides with another user's) can obtain a token and read
> usage under that other user's scope. Configure the IdP so `preferred_username` cannot be
> self-edited, or point `llm-token.audience.username-claim` at an immutable claim such as `sub`.

## Endpoints

| Method | Path | Authentication | Purpose |
|---|---|---|---|
| GET | `/` | OIDC login | Redirects to `/token` |
| GET | `/token` | OIDC login | Token generation page |
| GET | `/app/token/form` | OIDC login | htmx fragment: reset the form |
| POST | `/app/token` | OIDC login | htmx fragment: issue a token |
| POST | `/api/token-exchange` | External OIDC bearer token | Exchange a trusted CI token for a short-lived LLM token |
| GET | `/.well-known/openid-configuration` | Public | OIDC discovery document |
| GET | `/openid/v1/jwks` | Public | Public signing keys |
| GET | `/usage` | OIDC login | Usage dashboard for the logged-in user |
| GET | `/usage/models` | OIDC login | Models and one model's detail (`?model=`) |
| GET | `/usage/requests` | OIDC login | The user's recent requests |
| GET | `/actuator/info` | Public | Build information, including the git commit |
| GET | `/actuator/health` | Public | Health check |

### Git information

The build runs `git-commit-id-maven-plugin`, which writes `git.properties` into the classpath, and
`management.info.git.mode=full` makes `/actuator/info` report it in full: branch, commit id, commit
time and author, tags, and whether the working tree was dirty. The file ships inside the jar and the
native image, so a running build can be traced back to its commit. A build outside a git checkout
omits the `git` section (`failOnNoGitDirectory=false`).

## Usage dashboard

`/usage` shows the logged-in user's own LLM usage: total requests and errors, the four token kinds
(input, output, cache read, cache creation), per-day and per-hour trends, the outcome and API
breakdowns, ranked models, the latency trace and distribution (hourly), and the newest requests.
It is read-only and queries a Tanzu GemFire for gRPC cluster directly; there is no tunnel to the
LLM API.

### One route per user

The LLM API records usage under the token's `aud`, so the dashboard reads the route
`AudienceResolver` derives — the same value the console puts in the issued token's `aud`. Every
query pins that route as a positional parameter, so a page can only ever show the logged-in user's
own usage. There is no `?route=` parameter; a hand-edited URL cannot read another user's data.
Traffic the API records under a route that is not the user's audience is not shown, and a user with
no such usage sees an empty page.

### Configuration

The cluster is reached read-only through its locators (or servers directly) with the client
certificate. All keys default to unset, in which case the dashboard says the cluster is not
configured and the rest of the console works.

| Environment variable | Property | Default |
|---|---|---|
| `LLM_TOKEN_USAGE_GEMFIRE_LOCATORS` | `llm-token.usage.gemfire.locators` | (none) |
| `LLM_TOKEN_USAGE_GEMFIRE_SERVERS` | `llm-token.usage.gemfire.servers` | (none) |
| `LLM_TOKEN_USAGE_GEMFIRE_CA_PEM` | `llm-token.usage.gemfire.ca-pem` | (system roots) |
| `LLM_TOKEN_USAGE_GEMFIRE_CERT_PEM` | `llm-token.usage.gemfire.cert-pem` | (none) |
| `LLM_TOKEN_USAGE_GEMFIRE_KEY_PEM` | `llm-token.usage.gemfire.key-pem` | (none) |
| `LLM_TOKEN_USAGE_GEMFIRE_SERVER_NAME` | `llm-token.usage.gemfire.server-name` | (the address's host) |
| `LLM_TOKEN_USAGE_GEMFIRE_TOKEN` | `llm-token.usage.gemfire.token` | (none) |
| `LLM_TOKEN_USAGE_GEMFIRE_TIMEOUT` | `llm-token.usage.gemfire.timeout` | `5s` |
| `LLM_TOKEN_USAGE_DAILY_REGION` | `llm-token.usage.daily-region` | `sluice_llm_usage_daily` |
| `LLM_TOKEN_USAGE_DETAIL_REGION` | `llm-token.usage.detail-region` | `sluice_llm_usage` |
| `LLM_TOKEN_USAGE_OUTCOMES` | `llm-token.usage.outcomes` | `true` |
| `LLM_TOKEN_USAGE_RECENT_REQUESTS` | `llm-token.usage.recent-requests` | `true` |

The locators are the cluster's gRPC (xDS) port. The certificate, key and CA are files on the file
system and must be kept outside this repository. A cluster that is down is a state, not an error
page: the navigation and the range stay, with the client's reason shown.

## Configuration

All settings have defaults except the OIDC client credentials.

| Environment variable | Property | Default |
|---|---|---|
| `LLM_TOKEN_USERNAME_CLAIM` | `llm-token.audience.username-claim` | `preferred_username` |
| `LLM_TOKEN_AUDIENCE_SUFFIX` | `llm-token.audience.suffix` | (empty) |
| `LLM_TOKEN_MAX_VALIDITY_HOURS` | `llm-token.max-validity-hours` | `8760` |
| `LLM_TOKEN_ISSUER` | `llm-token.issuer` | (empty: request host) |
| `LLM_TOKEN_API_BASE_URL` | `llm-token.api.base-url` | `https://<audience>` |
| `OIDC_CLIENT_ID` | `spring.security.oauth2.client.registration.oidc.client-id` | `llm-token-console` |
| `OIDC_CLIENT_SECRET` | `spring.security.oauth2.client.registration.oidc.client-secret` | `not-set` |
| `OIDC_CLIENT_NAME` | `spring.security.oauth2.client.registration.oidc.client-name` | `OIDC` |
| `OIDC_ISSUER_URI` | `spring.security.oauth2.client.provider.oidc.issuer-uri` | (required) |
| `OIDC_REDIRECT_URI` | `spring.security.oauth2.client.registration.oidc.redirect-uri` | `{baseUrl}/login/oauth2/code/{registrationId}` |
| `OIDC_SCOPES` | `spring.security.oauth2.client.registration.oidc.scope` | `openid,email,profile,groups` |

Only the issuer URI is needed. Spring Boot resolves the authorization, token, userinfo and JWKS
endpoints from the issuer's discovery document when the application starts, so the identity provider
must be reachable at startup. Setting any of those endpoints explicitly is not necessary and they
would override the discovered values.

`LLM_TOKEN_ISSUER` and `OIDC_REDIRECT_URI` are optional. When unset, the console derives the
advertised issuer, the JWT `iss` and the OAuth `redirect_uri` from the request host. Set them to
absolute URLs when a reverse proxy does not forward the `Host` header, so the discovery document,
the issued tokens and the OAuth callback stay on the public URL.

### Model list

After issuing a token the console calls `/v1/models` on the LLM API with that token and shows the
models the token can call. The API host is the audience of the token, i.e. the user's own API host;
set `llm-token.api.base-url` when the API runs somewhere else. The token is only ever sent to that
host. When the API cannot be reached, the page still shows the token and says the API is currently
unavailable.

The token page also shows copyable samples for the OpenAI Chat Completions, OpenAI Responses,
Anthropic Messages APIs and Claude Code, one tab each. Every sample assigns `API_URL` (the same
host), the issued `API_TOKEN` and the first available model as `API_MODEL`; further models follow as
commented-out `API_MODEL` lines that can be enabled to switch models. Before a token is issued the samples are
shown with `CHANGEME` for those two values, and issuing a token or reopening the form fills or resets
them in place. Each sample asks for low reasoning effort: `reasoning_effort: "low"` (Chat
Completions), `reasoning: {"effort": "low"}` (Responses), and `output_config: {"effort": "low"}` with
adaptive thinking (Messages). The Claude Code tab exports the Anthropic-compatible environment
variables (`ANTHROPIC_BASE_URL`, `ANTHROPIC_AUTH_TOKEN`, the model aliases and
`CLAUDE_CODE_EFFORT_LEVEL=low`) and then runs `claude`.

### Per-group token lifetime

The longest token lifetime a user may request is derived from the groups in the OIDC groups claim.
Configure one upper bound per group in hours:

```properties
llm-token.groups.claim=groups
llm-token.groups.max-validity[maki-llm\:trial]=1h
llm-token.groups.max-validity[maki-llm\:bronze]=2d
llm-token.groups.max-validity[maki-llm\:silver]=14d
llm-token.groups.max-validity[maki-llm\:gold]=30d
llm-token.groups.max-validity[maki-llm\:platinum]=365d
```

- Values use Spring Boot's duration format, e.g. `8h`, `2d`, `14d`.
- The effective bound is the longest bound among the user's groups.
- Each configured bound is clamped to `[1 hour, llm-token.max-validity-hours]`.
- A user in no configured group cannot issue tokens (bound 0); the form is disabled.
- Group names containing `.`, `:` or `@` need the bracket notation and escaping as shown
  above; in YAML, quote the key instead.

The token page lists the user's groups and shows the applicable bound with the groups that set it.

### CI token exchange

CI jobs can exchange a trusted OIDC provider's JWT (for example, a GitHub Actions OIDC token) for a
short-lived LLM token. The console verifies the external token against the provider's discovery
document and JWKS, checks the configured role, and re-signs a token with its own key. The LLM API
keeps validating the same JWKS; no change is needed there.

The endpoint is disabled by default:

```properties
llm-token.exchange.enabled=true
llm-token.exchange.max-validity=15m

llm-token.exchange.roles[github-making].issuer=https://token.actions.githubusercontent.com
llm-token.exchange.roles[github-making].bound-audiences[0]=llm-token-console
llm-token.exchange.roles[github-making].bound-claims-type=glob
llm-token.exchange.roles[github-making].bound-claims.sub[0]=repo:making/*:ref:refs/heads/main
llm-token.exchange.roles[github-making].bound-claims.sub[1]=repo:making/*:ref:refs/heads/develop
llm-token.exchange.roles[github-making].user-claim=actor
llm-token.exchange.roles[github-making].ttl=10m
llm-token.exchange.roles[github-making].route=example.llm.example.com
```

The role fields mirror a Vault JWT auth role:

| Field | Meaning |
|---|---|
| `issuer` | The external provider's issuer URL. HTTPS is required (HTTP is allowed for loopback). |
| `bound-audiences` | The external token's `aud` must contain one of these values exactly. |
| `bound-claims-type` | `string` (default) or `glob`. |
| `bound-claims` | Every configured claim must match. The patterns of one claim are alternatives. |
| `user-claim` | The claim used as the issued token's `sub`. Default `sub`. |
| `ttl` | The default issued token lifetime. Clamped to `llm-token.exchange.max-validity`; a request can override it with `?ttl=`. |
| `route` | The issued token's `aud`, i.e. the LLM API route and usage route. |

In a glob, `*` and `?` do not cross `/`, matching Vault's `path.Match`. A claim whose value is an
array matches when any element matches.

`max-validity` must be between 5 minutes and 2 hours. A CI job uses the exchanged token for its
whole run and cannot refresh it, so set `max-validity` and the role's `ttl` longer than the longest
job. A job that outlives its token fails with `401` in the middle of the run.

`bound-audiences` is the intended-recipient check, not an org restriction. Any workflow can request
any audience, so the org and repository restriction comes from `bound-claims`. Use a dedicated
audience such as `llm-token-console` so that a token minted for another service cannot be replayed
to the console. Pinning `repository_id` and `workflow_ref` is stronger than matching repository
names in `sub`, because names can be reused after a rename or transfer.

The exchange is stateless and uses the external token as the bearer credential:

```bash
curl -sS -X POST "$CONSOLE_URL/api/token-exchange" \
  -H "Authorization: Bearer $EXTERNAL_TOKEN"
```

Pass `?ttl=` to choose the lifetime for this exchange, for example `?ttl=45m`. It overrides the
role's `ttl` and must be between 5 minutes and `max-validity`; anything else returns `400`. Without
it the role's `ttl` applies.

```json
{
  "access_token": "eyJ...",
  "token_type": "Bearer",
  "expires_in": 600,
  "scope": "llm:invoke",
  "audience": "cicd"
}
```

The issued token carries `ci_issuer` and `ci_rule` in addition to the normal claims. The external
token's `jti` is remembered until it expires, so the same token cannot be exchanged twice on the
same instance. A missing `Authorization` header returns `400`; an invalid, expired, replayed or
unknown-issuer token returns `401`; a token that matches no role returns `403`; and an unreachable
provider returns `503`.

#### GitHub Actions

```yaml
permissions:
  id-token: write
  contents: read

jobs:
  llm:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/github-script@v7
        id: oidc
        with:
          script: |
            core.setOutput('token', await core.getIDToken('llm-token-console'))

      - name: Exchange for an LLM token
        run: |
          RESPONSE=$(curl -sS -X POST "$CONSOLE_URL/api/token-exchange" \
            -H "Authorization: Bearer ${{ steps.oidc.outputs.token }}")
          echo "LLM_TOKEN=$(echo "$RESPONSE" | jq -r .access_token)" >> "$GITHUB_ENV"

      - run: |
          curl "$API_URL/v1/chat/completions" \
            -H "Authorization: Bearer $LLM_TOKEN" \
            -H "Content-Type: application/json" \
            -d '{"model":"...","messages":[{"role":"user","content":"Hello"}]}'
```

### Signing keys

By default the console generates an ephemeral RSA key pair at startup and logs a warning. Tokens
become invalid when the process restarts, and the JWKS changes. Configure a persistent key pair in
production:

```properties
llm-token.jwt.public-key=file:/etc/llm-token-console/public.pem
llm-token.jwt.private-key=file:/etc/llm-token-console/private.pem
```

Both keys must be RSA in PEM format. When neither is set the ephemeral key pair is used; setting only
one fails startup.

## Run

```bash
export OIDC_CLIENT_ID=your-client-id
export OIDC_CLIENT_SECRET=your-client-secret
export OIDC_ISSUER_URI=https://idp.example.com
./mvnw spring-boot:run
```

Open `http://localhost:8080/`.

## Build and test

```bash
./mvnw spring-javaformat:apply test
```

The browser E2E test uses Playwright with Chromium. The build installs Chromium in the
`process-test-classes` phase, so a plain `./mvnw test` is enough. When running the test from an IDE, run
`./mvnw process-test-classes` once beforehand.

Skipping the tests also skips the browser install: `-DskipTests` or `-Dmaven.test.skip=true` sets
`exec.skip=true` automatically. The install itself is idempotent; when the matching Chromium revision is
already cached it only performs a version check.

The E2E test starts a mock OIDC provider in-process, logs in through it, generates a token, and verifies
the token against the application's own discovery document and JWKS.

### Native image

```bash
./mvnw -Pnative native:compile
./target/llm-token-console
```

The `native` profile runs Spring AOT processing and then GraalVM `native-image`, so `JAVA_HOME` must
point to a GraalVM JDK. Startup takes well under a second.

JMustache reads the accessors of view model objects reflectively. A record used as a view model
therefore needs a `RuntimeHintsRegistrar` that registers its methods, as `LoginController` does for
`OidcProvider`; without it the login page fails with `No method or field with name 'registrationId'`.
`UsageRuntimeHints` registers the usage dashboard's view records the same way. The GemFire client's
protobuf and Netty settings live in `META-INF/native-image/am.ik.llmtoken/` (`reflect-config.json`
and the `-netty` group's `native-image.properties`).

### Static resources

The build bundles the client scripts in `src/main/resources/static/js` into `app.min.js` with the
Closure Compiler (`closure-compiler-maven-plugin`). Vendored files under `vendor/` are not bundled.

The templates reference CSS, JS and the favicon through the `src` lambda (`MustacheConfig`), which
adds a content hash to the URL. Together with
`spring.web.resources.chain.strategy.content.enabled=true` this allows a one-year cache (a new icon
is fetched as soon as it changes), and `server.compression.enabled=true` compresses the responses.
