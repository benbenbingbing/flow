# Production deployment

The production topology separates four trust and lifecycle boundaries:

- `migration`: one-shot Flyway and complete Flowable schema migration with the
  schema database identity.
- `bootstrap`: one-shot, versioned catalog and administrator initialization
  with the runtime database identity.
- `schema-worker`: fenced consumers that are the only long-running workloads
  allowed to use the schema identity.
- `server`: horizontally scalable runtime Pods with DML-only database access.

The web tier is stateless. Uploaded objects must use shared S3-compatible
storage; local filesystem storage is not a supported multi-Pod configuration.

## Required secret keys

Create the Secret named by `global.existingSecret` outside Helm, preferably
through External Secrets, Sealed Secrets, or the platform secret manager:

| Key | Purpose |
| --- | --- |
| `db-username`, `db-password` | DML-only runtime identity |
| `schema-db-username`, `schema-db-password` | Migration and DDL identity |
| `jwt-secret` | JWT signing secret |
| `bootstrap-admin-password` | Initial administrator activation |
| `s3-access-key`, `s3-secret-key` | Shared object storage |
| `open-api-private-key`, `open-api-public-key` | Current Open Integration RSA signing pair when `openApi.enabled=true` |

The configuration migration signing key is stored in `sys_global_setting` and
managed under **系统管理 → 全局设置 → 配置迁移签名密钥**. V091 initializes a
random key per database. Changes take effect immediately; packages generated
before a change keep their original signature. A signature mismatch requires
explicit source confirmation before import; file integrity checks still apply.
Environment variables and Helm Secrets no longer provide this key.

Do not reuse the runtime and schema database users. Rotate application secrets
through the secret manager and a controlled rolling deployment.

The Open Integration keys must be PKCS#8 private and X.509 public PEM files
from the same RSA key pair, with a minimum size of 2048 bits. Configure a
stable, versioned `openApi.keyId`. Historical verification public keys are
optional and are projected from the same external Secret:

```yaml
openApi:
  enabled: true
  issuer: https://flow.example.com
  keyId: signing-2026-07
  privateKeySecretKey: open-api-private-key
  publicKeySecretKey: open-api-public-key
  previousPublicKeys:
    - keyId: signing-2026-06
      secretKey: open-api-public-key-2026-06
      fileName: signing-2026-06.pem
```

Never place PEM data in a Helm values file. Keep at most three historical
public keys and remove each one after the maximum access-token lifetime plus
the rollout safety margin.

Open Integration ignores forwarded client-address headers by default. When it
runs behind a trusted ingress, set `openApi.trustForwardedHeaders=true` and
list only the ingress or load-balancer networks in
`openApi.trustedProxyCidrs`. The service walks `X-Forwarded-For` from the
nearest hop toward the client and ignores the header entirely when the direct
peer is not trusted.

## Browser login over HTTP or HTTPS

Refresh Token cookies follow the browser-facing protocol, including when a proxy
terminates TLS and forwards plain HTTP to the server. Deployment templates default
to `Secure=true`; production also accepts an explicit `false` for same-origin HTTP
deployments. With `Secure=true`, a browser visiting an ordinary HTTP address cannot
store/send the refresh cookie, so login can succeed while a page reload receives
401 from `/api/auth/refresh` and returns to the login page.

For a same-origin HTTP deployment, set this in the target host's deployment `.env`
or inject it into the server environment:

```dotenv
AUTH_SESSION_COOKIE_SECURE=false
```

For Helm, set `application.authSessionCookieSecure: false` in the deployment values.
For direct server startup, supply the same environment variable. Leave
`AUTH_SESSION_COOKIE_PATH` unset and keep `SameSite=Lax` when pages and APIs
share an origin.
HTTP sends the refresh credential without transport encryption. When the browser
entry point uses HTTPS, set the value back to `true` even if the proxy's upstream
connection remains HTTP.

Apply the updated server image and recreate/restart the server so both the code and
environment take effect; older images still reject non-Secure cookies under the
`production` profile. Changing the environment requires recreating Compose
containers rather than only running `docker compose restart`. Log in again after
the change and confirm that `/api/auth/refresh` sends `flow_refresh_token` and
returns 200 when the page reloads.

## Hosting Flow under a path prefix

Set `FLOW_WEB_CONTEXT_PATH=/flow` in the Compose deployment `.env`, or set
`web.contextPath: /flow` in Helm values. With the current web image, the same
setting moves the admin sign-in to `/flow/login`, the mobile app to `/flow/m/`,
and the browser API to `/flow/api/`. The web container serves the SPA entry for
deep links. By default, the browser scopes the refresh cookie to the directory of
the public login URL, such as `/flow/api/auth`. Login, refresh, logout, and
password change must use that same public directory.

For a separate reverse proxy or gateway, route `/flow` and `/flow/…` to the
web container on port 8080 and forward the request path with its prefix intact.
The Helm Ingress sets this route from `web.contextPath` when enabled. Embed
continues to use its separate host and ingress paths. Leave the setting empty
or use `/` for a root deployment.

For a standalone static build, run `FLOW_WEB_CONTEXT_PATH=/flow npm run build`
from `workflow-frontend`. Configure the gateway to serve the build under `/flow`,
return the corresponding entry HTML for SPA routes, and forward `/flow/api/` to
the server's `/api/`. If `AUTH_SESSION_COOKIE_PATH` is explicitly configured,
ensure the `Set-Cookie` header reaching the browser uses the public auth path.
If `VITE_API_BASE_URL` is configured, set it to the actual public API URL.

## Optional Nacos service registration

Nacos discovery is disabled by default. The application uses an existing Nacos
Server; these templates do not deploy one. Compose forwards the `NACOS_*`
variables from [`.env.example`](.env.example) to the long-running `server` only.
After enabling it, rebuild the server image and recreate the server container.
Use an address reachable from inside the container, and advertise an instance IP
and port reachable by its consumers. `NACOS_DISCOVERY_PORT=-1` uses the actual
HTTP port (8080 in Compose), not the management port or host port mapping.

For Helm, add the following to the target environment's values:

```yaml
nacos:
  enabled: true
  serverAddr: nacos.example.internal:8848
  namespace: your-namespace-id
  group: DEFAULT_GROUP
  clusterName: DEFAULT
  serviceName: workflow-server
  registerEnabled: true
  authEnabled: true
networkPolicy:
  nacosCIDRs:
    - 10.0.2.10/32 # Replace with the resolved Nacos server network.
  nacosPorts: [8848, 9848]
```

With `authEnabled=true`, add `nacos-username` and `nacos-password` to
`global.existingSecret`, or select different keys with `usernameSecretKey` and
`passwordSecretKey`. Only the server Deployment reads them. Each server Pod
registers its own Pod IP and HTTP port. Bootstrap, migration and schema workers
do not register. Credentials must not be put in values files.

`namespace` is the namespace ID, not its display name. An empty value selects
public; the selected Spring Cloud Alibaba 2025.0 line requires Nacos Server 3.x
for public, as described in the [official quick start](https://sca.aliyun.com/docs/2025.x/user-guide/nacos/quick-start/).
Allow both the main port and client gRPC port (main port + 1000) through firewalls
and proxies; see the [Nacos port documentation](https://nacos.io/en/docs/latest/manual/admin/deployment/deployment-overview/).
The chart requires `networkPolicy.nacosCIDRs` when discovery and NetworkPolicy
are enabled. Adjust `nacosPorts` for a custom Nacos main port.

Service registration does not grant consumers network access to server Pods.
The chart's default ingress policy allows the web tier only; add a policy for
the intended consumers to reach TCP 8080, and ensure they can route to Pod IPs.
For discovery-only use (`registerEnabled=false`), allow any required downstream
business service egress separately. Nacos discovery does not change the web
tier's static upstream or load remote application configuration.

Check the Nacos service list in the configured namespace/group for
`workflow-server` instances, and verify their addresses from the consumer network.
Registration failures stop startup when registration is enabled. No live Nacos
server is needed when discovery remains disabled.

## Release gates

1. Pin server and web images by real `sha256:` digest. Mutable tags are rejected
   unless `global.allowMutableImages=true`.
2. Replace the example database and object-storage NetworkPolicy CIDRs with the
   target environment's stable resolved networks. Empty external CIDR lists are
   rejected; Kubernetes NetworkPolicy does not accept DNS names.
3. Confirm the database backup is restorable and object storage has versioning,
   encryption, retention, and lifecycle policy.
4. Validate the release:

   ```bash
   helm lint deploy/helm/flow --strict -f values.production.yaml
   helm template flow deploy/helm/flow -f values.production.yaml |
     kubectl apply --dry-run=server -f -
   ```

5. Install with rollback on application failure:

   ```bash
   helm upgrade --install flow deploy/helm/flow \
     --namespace flow --create-namespace \
     --values values.production.yaml \
     --rollback-on-failure --wait --timeout 15m
   helm test flow --namespace flow
   ```

6. Verify both runtime replicas, PDBs, HPA, ingress TLS, metrics scraping,
   alert delivery, and a real authenticated upload/download/delete smoke test.

Database migrations are forward-only. Helm rollback reverts workloads, not
schema. Follow [deployment.md](runbooks/deployment.md) for rollback decisions.

## Capacity model

Keep total database connections below the database limit:

```text
server.maxReplicas * server.pool.databaseMax
+ schemaWorker.replicas
+ migration/bootstrap headroom
< database max_connections * 0.8
```

Size thread pools from measured blocking time and downstream capacity. HPA
cannot compensate for database or object-storage saturation.
