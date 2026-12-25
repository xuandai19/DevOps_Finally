# Security and TLS configuration patch

## Changes

- VPS gateway binding now defaults to `127.0.0.1` in `.env.vps.example` and in the Compose fallback. Production traffic is expected to reach the gateway through the host-level Nginx TLS reverse proxy in `deploy/proxy/nginx/`.
- `deploy/smoke-test.sh` supports `--tls https://host` and `--local-http`. Plain HTTP to a non-loopback host is rejected. The deployment script explicitly uses `--local-http` for its on-host smoke test.
- `InternalAuth` signature format is v2 and covers HTTP method, normalized raw path, canonical raw query, SHA-256 digest of the raw request body, user ID, role, timestamp, and a random 256-bit nonce.
- Each service verifies and atomically claims a nonce once, retaining it until the signed timestamp's acceptance window expires. Both gateway and service enforce the same 1 MiB signed-body limit.
- Gateway buffers and replays the exact request bytes after signing. Its signing filter runs inside the Gateway Retry chain (before Netty routing), so each GET retry receives a fresh nonce. Servlet services read the request body once for verification and expose the same bytes to the controller.
- `RemoteCallerFactory`, integration-test interceptors, gateway tests, and MockMvc service tests were updated for the v2 format.
- README, `.gitignore`, and `.dockerignore` explain the two intentionally different environment templates. There is intentionally no generic `.env.example`.

## Compatibility and scope

- No database schema or Flyway migration was changed.
- `ApiKeyGlobalFilter` was not changed.
- `InternalAuthFilter` continues to bypass `/actuator/**` and `/internal/alertmanager/webhook`, preserving the webhook's independent Bearer-secret authentication.

## Replay-store limitation

The nonce cache is in-memory and per JVM. It is appropriate for the current single-replica-per-service Compose deployment, but it is cleared on process restart and is not shared across replicas. For horizontal scaling or anti-replay guarantees across restarts, replace the in-memory claim with a shared atomic store such as Redis `SET key value NX EX/PX` using the computed remaining validity TTL.

## Validation performed in this workspace

- JDK-only `InternalAuth` classes compiled with `javac`; a runtime sanity check verified valid signature acceptance, query tampering rejection, and duplicate-nonce rejection.
- `InternalAuthFilter` syntax compiled against lightweight Servlet/Spring API stubs.
- `bash -n` passed for `deploy/smoke-test.sh` and `deploy/deploy.sh`; smoke-test help and non-loopback HTTP rejection checks passed.
- `nginx -t` passed for both the TLS site template and ACME bootstrap template.

## Validation not completed

The Gradle Wrapper could not download Gradle 8.14.3 because `services.gradle.org` did not resolve DNS in this environment. Therefore full Spring compilation, JUnit tests, Checkstyle (`maxWarnings = 0`), JaCoCo, Docker Compose runtime, image build, and end-to-end smoke testing remain to be run in an environment with Gradle/Maven and Docker access.
