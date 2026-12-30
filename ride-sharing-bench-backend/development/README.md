# Development environment

Everything the backend needs runs in **minikube**, namespace `ride-sharing-bench`, and is
reached from this machine through the minikube **ingress** under public-style names. The
backend itself runs in **IntelliJ** (or `./gradlew bootRun`) on `localhost:8080`.

| Service  | From the host                                        | In-cluster                         |
|----------|------------------------------------------------------|------------------------------------|
| Keycloak | `https://login.ride-sharing-bench.juergenareiss.dev`    | `keycloak.ride-sharing-bench.svc:8080` |
| MongoDB  | `mongodb.ride-sharing-bench.juergenareiss.dev:27017`    | `mongodb.ride-sharing-bench.svc:27017` |
| Postgres | — (Keycloak's database only)                         | `postgres.ride-sharing-bench.svc:5432` |
| Mailpit  | `https://mail.ride-sharing-bench.juergenareiss.dev`     | `mailpit.ride-sharing-bench.svc:1025` (SMTP) |

## Prerequisites

- minikube (docker driver), started: `minikube start`
- Python 3.11+ with `requests`, `PyYAML`, `cryptography` (`pip install -r requirements.txt`;
  usually already installed)
- No kubectl needed: the scripts use the Kubernetes HTTP API directly, with the
  credentials of your kube config. They refuse to run unless the current context is
  `minikube` (`KUBE_CONTEXT` in `local.env` to change that).

## TL;DR

```bash
python3 development/setup-environment.py      # set up / converge everything (idempotent)
# once: add the printed line to /etc/hosts, e.g.
#   192.168.49.2 login.ride-sharing-bench.juergenareiss.dev mongodb.ride-sharing-bench.juergenareiss.dev mail.ride-sharing-bench.juergenareiss.dev
# once: import development/certs/dev-ca.crt into your browser as an authority
# IntelliJ: run RideSharingBenchApplication with active profile "dev"

python3 development/delete-environment.py     # delete the namespace with ALL data
```

## Scripts

| Script | What it does |
|---|---|
| `setup-environment.py` | enables the minikube ingress addon if needed, creates the dev CA + wildcard certificate, applies `k8s/*.yaml` (server-side apply), opens the TCP passthrough for MongoDB, waits for all workloads, configures Keycloak, then checks access via the real host names. Re-run any time — e.g. after `minikube start` or a manifest change. |
| `delete-environment.py [--yes] [--certs]` | deletes the namespace (all workloads and volumes) and this project's TCP passthrough entries on the shared ingress controller. Other namespaces (cdrm, ...) are untouched. `--certs` also deletes the dev CA (re-import needed afterwards). |
| `dump-benches.py` | saves the benches collection to `data/mongodump/` (mongodump, **in git**). Run it after editing benches you want to keep, then commit the dump. |
| `keycloak/configure_keycloak.py` | realm, client, roles, test users — called by the setup, can be run alone. |

| Path | What |
|---|---|
| `k8s/*.yaml` | manifests; `${NAMESPACE}` and `${DOMAIN}` are filled in by the setup |
| `devlib/kube.py` | tiny Kubernetes HTTP API client (kube config, server-side apply, waits) |
| `devlib/config.py` | namespace, domain, host names, TCP ports, manifest list — **start here when adding a service** |
| `devlib/certs.py` | dev CA + `*.ride-sharing-bench.juergenareiss.dev` certificate (in `certs/`, git-ignored) |
| `devlib/resolve.py` | lets the scripts use the public names before `/etc/hosts` is edited |
| `devlib/mongotools.py` | mongodump / mongorestore / mongosh from the `mongo:7.0` image (Docker) against the minikube MongoDB |
| `data/mongodump/` | the bench dump; a fresh environment gets it from the setup (only into an empty collection) |
| `local.env.example` | copy to `local.env` (git-ignored) to override `DEV_DOMAIN` / `KUBE_CONTEXT` |

## Keycloak

Admin console: `https://login.ride-sharing-bench.juergenareiss.dev/admin/` — `admin` / `admin`.

- Realm `ride-sharing-bench`, public client `ride-sharing-bench` (PKCE, redirect
  `http://localhost:5173/*`, password grant enabled for curl — dev only).
- Client role `bench-admin` → the backend's `ROLE_bench-admin` (prepared for the coming
  authorization rules; today any logged-in user may create/update/delete).
- An audience mapper puts `ride-sharing-bench` into `aud`; the backend rejects tokens without it.
- Test users — **all with password `Mitfahrbank-Test-2026`**, the email is the username:
  `public1@ride-sharing-bench.juergenareiss.dev`, `public2@…` (no roles, members of the public),
  `bench-admin@…` (role `bench-admin`), `fahrer@verkehrsbetriebe.example` (member of the
  dummy organization). New test users go into `TEST_USERS` in `keycloak/configure_keycloak.py`.
- Accounts: self-registration (email + name; the password is set after clicking the link in
  the verification mail — Keycloak's protection against registering someone else's
  address), password reset by mail, password change from the apps. Mails go to
  **Mailpit**: `https://mail.ride-sharing-bench.juergenareiss.dev` (add `mail.…` to `/etc/hosts`).
- Password policy: at least 12 characters, not the email, not on the blacklist
  (`keycloak/password-blacklist/`, the NCSC list of the 100,000 most used passwords, as in
  CDRM). The login theme `ride-sharing-bench` (`keycloak/theme/`) shows these rules on every
  "new password" page; theme, blacklist and provider jars reach Keycloak as ConfigMaps
  (`keycloak/assets.py`).
- Login pages follow the app's language (`ui_locales`); the verification mail too.
- Organizations are enabled (identity-first login: email first, then password), with the
  dummy organization *Beispiel-Verkehrsbetriebe* (`verkehrsbetriebe.example`); tokens of
  members carry `"organization": ["beispiel-verkehrsbetriebe"]`.
- Social logins (Google, Facebook, Apple — the latter via the
  [apple-identity-provider](https://github.com/klausbetz/apple-identity-provider-keycloak)
  extension): put the credentials into `local.env` (see `local.env.example`) and re-run the
  setup; without them the buttons don't appear.
- The mobile app stays logged in (offline session, 180 days without use); the web app's
  session ends with the browser tab.
- Switching the realm to email usernames needed a fresh realm:
  `python3 development/setup-environment.py --recreate-realm` (deletes all users).

Token for curl / the `.http` files:

```bash
curl -s https://login.ride-sharing-bench.juergenareiss.dev/realms/ride-sharing-bench/protocol/openid-connect/token \
  --cacert development/certs/dev-ca.crt \
  -d client_id=ride-sharing-bench -d grant_type=password -d username=public1@ride-sharing-bench.juergenareiss.dev -d password=Mitfahrbank-Test-2026 \
  | python3 -c "import json,sys; print(json.load(sys.stdin)['access_token'])"
```

Every client — browser, backend in IntelliJ, curl — reaches Keycloak by the same name, so
the token's `iss` is always `https://login.ride-sharing-bench.juergenareiss.dev/realms/ride-sharing-bench`.

## MongoDB

Single-node replica set `rs0`, MongoDB **7.0** (8.x is affected by a bug on Linux kernels
6.19.0–7.0.13, SERVER-121912; minikube shares the host kernel). No authentication — dev
only; the minikube IP is only reachable from this machine.

```
mongodb://mongodb.ride-sharing-bench.juergenareiss.dev:27017/ride-sharing-bench?replicaSet=rs0&directConnection=true
```

`directConnection=true` matters: without it the driver would switch to the replica set's
in-cluster member name, which the host can't resolve. Works as is in MongoDB Compass,
IntelliJ's database tool or `mongosh`.

**Benches in a fresh environment:** the setup restores `data/mongodump/` (mongorestore)
when the benches collection is empty — an environment with benches is never overwritten.
The dump's `benches.metadata.json` holds the collection's UUID, which is new in every
environment: a re-dump right after a setup changes only that line.

## How the ingress is used

- **HTTP(S)** (Keycloak, later more): a normal `Ingress` per host name; TLS ends at
  ingress-nginx with the wildcard certificate signed by the dev CA.
- **TCP** (MongoDB, later Kafka): host-name routing is impossible for raw TCP, so
  ingress-nginx forwards a port: `tcp-services` ConfigMap entry `27017 → ride-sharing-bench/mongodb:27017`
  plus a `hostPort` on the controller. The host name is just a name for the minikube IP;
  the port selects the service — one port per service.

## Adding a service

1. Manifest in `k8s/` (use `${NAMESPACE}` / `${DOMAIN}`), add it to `MANIFESTS` in `devlib/config.py`.
2. HTTP: add an `Ingress` (host `<name>.${DOMAIN}`, TLS secret `dev-ingress-tls`).
   TCP: add the port to `TCP_SERVICES` (e.g. Kafka `9092`, advertised as `kafka.<domain>:9092`).
3. Add the host to `HOSTS` in `devlib/config.py` and to `/etc/hosts`.
4. If it should block the setup until ready: add a `wait_ready` call in `setup-environment.py`.

## Backend in IntelliJ

Run configuration: main class `dev.juergenreiss.ridesharingbench.RideSharingBenchApplicationKt`,
active profile `dev`, working directory = the `ride-sharing-bench-backend` module (IntelliJ's
default — `application-dev.yaml` loads the dev CA from `development/certs/dev-ca.crt`).

Security is **on** in the dev profile: reading is public, create/update/delete need a
token (log in to the web app as `public1@ride-sharing-bench.juergenareiss.dev` / `Mitfahrbank-Test-2026`). For a quick experiment without it:

- IntelliJ: environment variable `RIDE_SHARING_BENCH_SECURITY_ENABLED=false`
- Gradle: `./gradlew bootRun --args='--ride-sharing-bench.security.enabled=false'`
  (an environment variable is not reliable here — Gradle's configuration cache keeps the
  bootRun environment of an earlier run).

The JVM trusts the dev CA through the Spring SSL bundle `dev-ca` — no changes to the JDK
truststore needed.

## Troubleshooting

- **Names don't resolve / wrong IP** — `minikube ip` changed (after `minikube delete`);
  update `/etc/hosts`.
- **Browser certificate warning** — import `certs/dev-ca.crt` as an authority; `.dev` is on the
  HSTS preload list, so browsers allow neither HTTP nor clicking through.
- **`minikube addons enable ingress` again** may reset the controller's ports — re-run the setup.
- **Logs**: `minikube kubectl -- -n ride-sharing-bench logs statefulset/mongodb` (or the
  Kubernetes dashboard: `minikube dashboard`).
