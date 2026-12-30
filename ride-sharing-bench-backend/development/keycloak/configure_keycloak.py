#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Configures Keycloak for ride-sharing-bench: realm, client, audience mapper, roles,
organizations, social logins, test users.

- Users sign in with their email address (it is the username), register themselves, verify
  their email, and can reset / change their password (mails go to Mailpit in dev).
- Password policy: at least MIN_PASSWORD_LENGTH characters, not the email, not one of the
  100,000 most used passwords (blacklist taken over from CDRM); the login theme
  "ride-sharing-bench" tells the user before they type (keycloak/theme, keycloak/assets.py).
- Login pages in the app's language: the apps send ui_locales (de / en).
- Organizations (e.g. a transport operator whose employees drive): enabled, with a dummy
  organization and one member; the token's "organization" claim lists the memberships.
- Google, Facebook, Apple: configured when their credentials are in development/local.env
  (see local.env.example) — otherwise left out (and removed if they were configured before).
- The mobile app stays logged in: offline sessions (scope offline_access) last
  OFFLINE_SESSION_IDLE_DAYS without use, with no maximum lifespan.

Talks to Keycloak's Admin REST API through the ingress, at its public URL
(https://login.<domain>, TLS verified against the dev CA). The host name is resolved to
the minikube IP inside this process (devlib/resolve.py), so no /etc/hosts entry is needed
yet. (The Kubernetes API server's service proxy is no alternative: it strips the
Authorization header, so the Admin API answers 401.) Idempotent: re-running is always safe.

Usage: python3 development/keycloak/configure_keycloak.py [--recreate-realm]
       (setup-environment.py calls it; --recreate-realm deletes the realm with all its users first)
"""
import sys
from pathlib import Path

import requests

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from devlib import config  # noqa: E402
from devlib import resolve  # noqa: E402
from devlib.kube import Kube  # noqa: E402
from keycloak import assets  # noqa: E402

ADMIN_USER = "admin"
ADMIN_PASSWORD = "admin"

REALM = "ride-sharing-bench"
REALM_DISPLAY_NAME = "Mitfahrbank"
# One public client for the web and the mobile app (PKCE); its client roles are what the backend maps
# to authorities (resource_access.ride-sharing-bench.roles, see SecurityConfig.kt), and its
# id is the audience the backend requires.
CLIENT_ID = "ride-sharing-bench"
WEB_APP_URL = "http://localhost:5173"
# ride-sharing-bench-mobile in the browser (npm run dev). The packaged app will need a
# custom-scheme redirect (dev.juergenreiss.ridesharingbench:/...) once native login exists.
MOBILE_APP_URL = "http://localhost:5174"
# The end-to-end tests run their own dev servers on these ports, independent of the
# developer's (playwright.config.ts in ride-sharing-bench-web / -mobile).
E2E_APP_URLS = ["http://localhost:5183", "http://localhost:5184"]
APP_URLS = [WEB_APP_URL, MOBILE_APP_URL, *E2E_APP_URLS]
ROLES = ["bench-admin"]
# The apps' languages (ride-sharing-bench-web/src/i18n/languages.ts); English is the default.
LOCALES = ["de", "en"]
DEFAULT_LOCALE = "en"

# At least MIN_PASSWORD_LENGTH characters (no composition rules — length beats them, as
# NIST SP 800-63B recommends), not the username / email, not on the blacklist.
PASSWORD_POLICY = " and ".join([
    f"length({assets.MIN_PASSWORD_LENGTH})",
    "maxLength(128)",
    "notUsername",
    "notEmail",
    f"passwordBlacklist({assets.BLACKLIST_NAME})",
])
# The app stays logged in as long as it is used at least this often.
OFFLINE_SESSION_IDLE_DAYS = 180

# Every test user has this password (it has to pass the policy, too).
TEST_PASSWORD = "Mitfahrbank-Test-2026"
# email (= username) -> (first name, last name, client roles). public1 is an ordinary
# member of the public: logged in, no roles; public2 a second one (driver and passenger in
# tests); public3/4 the same pair for the mobile e2e tests' second device (Keycloak refuses
# simultaneous logins of one user). bench-admin carries the role for the coming
# authorization rules.
TEST_USERS = {
    f"public1@{config.DOMAIN}": ("Public", "1", []),
    f"public2@{config.DOMAIN}": ("Public", "2", []),
    f"public3@{config.DOMAIN}": ("Public", "3", []),
    f"public4@{config.DOMAIN}": ("Public", "4", []),
    f"bench-admin@{config.DOMAIN}": ("Bench", "Admin", ["bench-admin"]),
}

# A dummy transport operator, standing in for e.g. a city's mobility company, whose
# employees would drive. ".example" is reserved (RFC 2606): no real company, no real mails.
ORGANIZATION = {
    "name": "Beispiel-Verkehrsbetriebe",
    "alias": "beispiel-verkehrsbetriebe",
    "description": "Dummy organization for development: drivers of a municipal mobility company.",
    "domains": [{"name": "verkehrsbetriebe.example", "verified": False}],
}
ORGANIZATION_MEMBERS = {f"fahrer@{ORGANIZATION['domains'][0]['name']}": ("Fahrer", "Beispiel", [])}

# 1 h access tokens — convenience for manual testing with curl / the .http files.
ACCESS_TOKEN_LIFESPAN_SECONDS = 3600


class Keycloak:
    def __init__(self, session: requests.Session, base_url: str):
        self.session = session
        self.base = base_url.rstrip("/")
        self.token: str | None = None

    def login(self) -> None:
        response = self.session.post(
            f"{self.base}/realms/master/protocol/openid-connect/token",
            data={"client_id": "admin-cli", "username": ADMIN_USER, "password": ADMIN_PASSWORD,
                  "grant_type": "password"},
            timeout=30,
        )
        response.raise_for_status()
        self.token = response.json()["access_token"]

    def call(self, method: str, path: str, ok: tuple[int, ...] = (200, 201, 204), **kwargs) -> requests.Response:
        response = self.session.request(
            method, f"{self.base}/admin/realms{path}",
            headers={"Authorization": f"Bearer {self.token}"}, timeout=30, **kwargs,
        )
        if response.status_code not in ok:
            raise RuntimeError(f"{method} {path} -> {response.status_code}: {response.text[:400]}")
        return response


def configure_realm(kc: Keycloak, recreate: bool) -> None:
    if recreate and kc.call("DELETE", f"/{REALM}", ok=(204, 404)).status_code == 204:
        print(f"    deleted realm {REALM} (all its users and sessions)")
    kc.call("POST", "", ok=(201, 409), json={"realm": REALM, "enabled": True})
    kc.call("PUT", f"/{REALM}", json={
        "realm": REALM,
        "enabled": True,
        "displayName": REALM_DISPLAY_NAME,
        "accessTokenLifespan": ACCESS_TOKEN_LIFESPAN_SECONDS,
        "internationalizationEnabled": True,
        "supportedLocales": LOCALES,
        "defaultLocale": DEFAULT_LOCALE,
        "loginTheme": assets.THEME_NAME,
        # Email is the username: one address, one account.
        "registrationAllowed": True,
        "registrationEmailAsUsername": True,
        "loginWithEmailAllowed": True,
        "duplicateEmailsAllowed": False,
        "editUsernameAllowed": False,
        "verifyEmail": True,
        "resetPasswordAllowed": True,
        "rememberMe": True,
        "passwordPolicy": PASSWORD_POLICY,
        # Self-registration invites password guessing: lock out after repeated failures.
        # Note: Keycloak (>= 25.0.6) also refuses a login while another one of the same user
        # is in progress (race attacks) — two devices logging in at the same instant.
        "bruteForceProtected": True,
        "failureFactor": 10,
        "quickLoginCheckMilliSeconds": 1000,
        "offlineSessionIdleTimeout": OFFLINE_SESSION_IDLE_DAYS * 24 * 3600,
        "offlineSessionMaxLifespanEnabled": False,
        "organizationsEnabled": True,
        # Login events (incl. the reason for failures) in the admin console, kept a week.
        "eventsEnabled": True,
        "eventsExpiration": 7 * 24 * 3600,
        "smtpServer": {
            "host": "mailpit", "port": "1025",
            "from": f"noreply@{config.DOMAIN}", "fromDisplayName": REALM_DISPLAY_NAME,
        },
    })


def configure_client(kc: Keycloak) -> str:
    body = {
        "clientId": CLIENT_ID,
        "name": "Ride-Sharing Bench",
        "enabled": True,
        "publicClient": True,
        "standardFlowEnabled": True,
        # Password grant: only so developers can fetch tokens with curl. Never in production.
        "directAccessGrantsEnabled": True,
        "redirectUris": [f"{url}/*" for url in APP_URLS],
        "webOrigins": APP_URLS,
        # Keycloak separates several post-logout URIs with "##".
        "attributes": {"pkce.code.challenge.method": "S256", "post.logout.redirect.uris": "##".join(f"{url}/*" for url in APP_URLS)},
    }
    kc.call("POST", f"/{REALM}/clients", ok=(201, 409), json=body)
    client_uuid = kc.call("GET", f"/{REALM}/clients", params={"clientId": CLIENT_ID}).json()[0]["id"]
    kc.call("PUT", f"/{REALM}/clients/{client_uuid}", json=body)  # converge on re-run
    # The memberships ("organization" claim) in every token; offline_access stays optional
    # (Keycloak's default) — the mobile app asks for it.
    # Keycloak keeps a scope in only one list: take it off the optional ones first.
    scopes = {s["name"]: s["id"] for s in kc.call("GET", f"/{REALM}/client-scopes").json()}
    kc.call("DELETE", f"/{REALM}/clients/{client_uuid}/optional-client-scopes/{scopes['organization']}", ok=(204, 404))
    kc.call("PUT", f"/{REALM}/clients/{client_uuid}/default-client-scopes/{scopes['organization']}")
    return client_uuid


def configure_audience_mapper(kc: Keycloak, client_uuid: str) -> None:
    """Puts the client id into the access token's "aud" — the backend rejects tokens
    without it, so a token minted for another client of this realm can't be replayed."""
    name = f"{CLIENT_ID}-audience"
    mappers = kc.call("GET", f"/{REALM}/clients/{client_uuid}/protocol-mappers/models").json()
    if any(m["name"] == name for m in mappers):
        return
    kc.call("POST", f"/{REALM}/clients/{client_uuid}/protocol-mappers/models", json={
        "name": name,
        "protocol": "openid-connect",
        "protocolMapper": "oidc-audience-mapper",
        "config": {"included.client.audience": CLIENT_ID, "id.token.claim": "false", "access.token.claim": "true"},
    })


def configure_roles(kc: Keycloak, client_uuid: str) -> dict:
    for role in ROLES:
        kc.call("POST", f"/{REALM}/clients/{client_uuid}/roles", ok=(201, 409), json={"name": role})
    return {r["name"]: r for r in kc.call("GET", f"/{REALM}/clients/{client_uuid}/roles").json()}


def ensure_user(kc: Keycloak, client_uuid: str, roles: dict, email: str, first: str, last: str,
                user_roles: list[str]) -> str:
    profile = {
        "username": email,
        "email": email,
        "emailVerified": True,
        "enabled": True,
        "firstName": first,
        "lastName": last,
    }
    found = kc.call("GET", f"/{REALM}/users", params={"username": email, "exact": "true"}).json()
    if found:
        user_id = found[0]["id"]
        kc.call("PUT", f"/{REALM}/users/{user_id}", json=profile)
    else:
        kc.call("POST", f"/{REALM}/users", json=profile)
        user_id = kc.call("GET", f"/{REALM}/users", params={"username": email, "exact": "true"}).json()[0]["id"]
    kc.call("PUT", f"/{REALM}/users/{user_id}/reset-password",
            json={"type": "password", "value": TEST_PASSWORD, "temporary": False})

    mapping = f"/{REALM}/users/{user_id}/role-mappings/clients/{client_uuid}"
    assigned = {r["name"] for r in kc.call("GET", mapping).json()}
    if missing := [roles[r] for r in user_roles if r not in assigned]:
        kc.call("POST", mapping, json=missing)
    if extra := [roles[r] for r in assigned - set(user_roles) if r in roles]:
        kc.call("DELETE", mapping, json=extra)
    print(f"    {email} / {TEST_PASSWORD}   roles: {', '.join(user_roles) or '-'}")
    return user_id


def configure_users(kc: Keycloak, client_uuid: str, roles: dict) -> None:
    for email, (first, last, user_roles) in TEST_USERS.items():
        ensure_user(kc, client_uuid, roles, email, first, last, user_roles)


def configure_organization(kc: Keycloak, client_uuid: str, roles: dict) -> None:
    def find() -> list[dict]:
        # "exact" matches the name (not the alias).
        return kc.call("GET", f"/{REALM}/organizations", params={"search": ORGANIZATION["name"], "exact": "true"}).json()

    found = find()
    if found:
        org_id = found[0]["id"]
        kc.call("PUT", f"/{REALM}/organizations/{org_id}", json={**found[0], **ORGANIZATION})
    else:
        kc.call("POST", f"/{REALM}/organizations", json=ORGANIZATION)
        org_id = find()[0]["id"]
    print(f"    organization {ORGANIZATION['name']} ({ORGANIZATION['domains'][0]['name']})")
    members = {m["username"] for m in kc.call("GET", f"/{REALM}/organizations/{org_id}/members").json()}
    for email, (first, last, user_roles) in ORGANIZATION_MEMBERS.items():
        user_id = ensure_user(kc, client_uuid, roles, email, first, last, user_roles)
        if email not in members:
            # The body is the user id as a JSON string.
            kc.call("POST", f"/{REALM}/organizations/{org_id}/members", json=user_id)


def social_providers() -> dict[str, dict]:
    """alias -> identity provider, for those whose credentials are in local.env."""
    def setting(name: str) -> str:
        return config.setting(name, "")

    providers = {}
    if setting("GOOGLE_CLIENT_ID") and setting("GOOGLE_CLIENT_SECRET"):
        providers["google"] = {
            "providerId": "google", "displayName": "Google", "trustEmail": True,
            "config": {"clientId": setting("GOOGLE_CLIENT_ID"), "clientSecret": setting("GOOGLE_CLIENT_SECRET"),
                       "defaultScope": "openid profile email", "syncMode": "IMPORT"},
        }
    if setting("FACEBOOK_APP_ID") and setting("FACEBOOK_APP_SECRET"):
        # Facebook doesn't guarantee a verified address: Keycloak verifies it itself.
        providers["facebook"] = {
            "providerId": "facebook", "displayName": "Facebook", "trustEmail": False,
            "config": {"clientId": setting("FACEBOOK_APP_ID"), "clientSecret": setting("FACEBOOK_APP_SECRET"),
                       "defaultScope": "email public_profile", "syncMode": "IMPORT"},
        }
    apple_key = setting("APPLE_PRIVATE_KEY_FILE")
    if setting("APPLE_SERVICE_ID") and setting("APPLE_TEAM_ID") and setting("APPLE_KEY_ID") and apple_key:
        key_path = Path(apple_key) if Path(apple_key).is_absolute() else config.DEV_DIR / apple_key
        providers["apple"] = {
            "providerId": "apple", "displayName": "Apple", "trustEmail": True,
            "config": {"clientId": setting("APPLE_SERVICE_ID"), "clientSecret": key_path.read_text(),
                       "teamId": setting("APPLE_TEAM_ID"), "keyId": setting("APPLE_KEY_ID"),
                       "defaultScope": "name email", "syncMode": "IMPORT"},
        }
    return providers


def configure_social_logins(kc: Keycloak) -> None:
    wanted = social_providers()
    existing = {p["alias"] for p in kc.call("GET", f"/{REALM}/identity-provider/instances").json()}
    for alias, provider in wanted.items():
        body = {"alias": alias, "enabled": True, **provider}
        if alias in existing:
            kc.call("PUT", f"/{REALM}/identity-provider/instances/{alias}", json=body)
        else:
            kc.call("POST", f"/{REALM}/identity-provider/instances", json=body)
    for alias in existing - wanted.keys():
        if alias in ("google", "facebook", "apple"):
            kc.call("DELETE", f"/{REALM}/identity-provider/instances/{alias}")
    configured = ", ".join(wanted) or "none (credentials in development/local.env, see local.env.example)"
    print(f"    social logins: {configured}")
    print(f"    redirect URI for the providers: https://{config.KEYCLOAK_HOST}/realms/{REALM}/broker/<google|facebook|apple>/endpoint")


def configure(kube: Kube, recreate: bool = False) -> None:
    resolve.pin([config.KEYCLOAK_HOST], resolve.minikube_ip())
    session = requests.Session()
    session.verify = str(config.CERT_DIR / "dev-ca.crt")
    kc = Keycloak(session, f"https://{config.KEYCLOAK_HOST}")
    kube.wait_for("keycloak admin login", lambda: kc.login() is None, timeout=180)
    configure_realm(kc, recreate)
    client_uuid = configure_client(kc)
    configure_audience_mapper(kc, client_uuid)
    roles = configure_roles(kc, client_uuid)
    configure_users(kc, client_uuid, roles)
    configure_organization(kc, client_uuid, roles)
    configure_social_logins(kc)


if __name__ == "__main__":
    configure(Kube(config.KUBE_CONTEXT), recreate="--recreate-realm" in sys.argv[1:])
    print("Keycloak configured.")
