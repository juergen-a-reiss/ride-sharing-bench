# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Files Keycloak loads at startup, shipped as ConfigMaps (keycloak.yaml mounts them):

- the login theme "ride-sharing-bench" (theme/): Keycloak's default plus password hints,
- the password blacklist (password-blacklist/, taken over from CDRM: the NCSC list of the
  100,000 most used passwords),
- provider jars: the "Sign in with Apple" identity provider (Keycloak has none built in).

`publish` returns a checksum of everything; keycloak.yaml puts it into a pod annotation,
so Keycloak restarts exactly when one of these changed.
"""
import hashlib
import urllib.request
from pathlib import Path

from devlib.kube import Kube

KEYCLOAK_DIR = Path(__file__).resolve().parent
THEME_DIR = KEYCLOAK_DIR / "theme"
BLACKLIST_FILE = KEYCLOAK_DIR / "password-blacklist" / "password-blacklist.txt"
PROVIDERS_DIR = KEYCLOAK_DIR / "providers"  # downloaded jars (git-ignored)

THEME_NAME = "ride-sharing-bench"
BLACKLIST_NAME = "password-blacklist.txt"
# Minimum password length — the realm's policy and the hint in the login theme.
MIN_PASSWORD_LENGTH = 12

# https://github.com/klausbetz/apple-identity-provider-keycloak — 1.18.0 for Keycloak >= 26.7 (runs on 26.8).
APPLE_PROVIDER_VERSION = "1.18.0"
APPLE_PROVIDER_URL = (
    "https://github.com/klausbetz/apple-identity-provider-keycloak/releases/download/"
    f"{APPLE_PROVIDER_VERSION}/apple-identity-provider-{APPLE_PROVIDER_VERSION}.jar"
)


def _theme_files() -> dict[str, bytes]:
    """ConfigMap key -> content; keys can't hold "/", so "__" stands for a directory level."""
    files = {}
    for path in sorted(THEME_DIR.rglob("*")):
        if path.is_file():
            content = path.read_bytes()
            if path.name == "password-hints.js":
                content = content.replace(b"__MIN_LENGTH__", str(MIN_PASSWORD_LENGTH).encode())
            files["__".join(path.relative_to(THEME_DIR).parts)] = content
    return files


def theme_items() -> list[dict]:
    """The volume's items: each key back at its path below /opt/keycloak/themes/<theme>/."""
    return [{"key": key, "path": key.replace("__", "/")} for key in _theme_files()]


def _blacklist() -> bytes:
    # Keycloak compares the lowercased password with the list: store it lowercased too
    # (the CDRM file has a few thousand mixed-case entries), one per line, no duplicates.
    lines = BLACKLIST_FILE.read_text(encoding="utf-8").splitlines()
    unique = dict.fromkeys(line.strip().lower() for line in lines if line.strip())
    return ("\n".join(unique) + "\n").encode()


def _apple_provider() -> tuple[str, bytes]:
    jar = PROVIDERS_DIR / f"apple-identity-provider-{APPLE_PROVIDER_VERSION}.jar"
    if not jar.exists():
        PROVIDERS_DIR.mkdir(exist_ok=True)
        expected = urllib.request.urlopen(APPLE_PROVIDER_URL + ".sha512", timeout=30).read().decode().split()[0]
        content = urllib.request.urlopen(APPLE_PROVIDER_URL, timeout=60).read()
        if hashlib.sha512(content).hexdigest() != expected:
            raise RuntimeError(f"checksum mismatch for {APPLE_PROVIDER_URL}")
        jar.write_bytes(content)
        print(f"  downloaded {jar.name}")
    return jar.name, jar.read_bytes()


def _config_map(name: str, namespace: str, data: dict[str, bytes], binary: bool = False) -> dict:
    import base64
    body = {"apiVersion": "v1", "kind": "ConfigMap", "metadata": {"name": name, "namespace": namespace}}
    if binary:
        body["binaryData"] = {k: base64.b64encode(v).decode() for k, v in data.items()}
    else:
        body["data"] = {k: v.decode("utf-8") for k, v in data.items()}
    return body


def publish(kube: Kube, namespace: str) -> str:
    """Creates / updates the ConfigMaps; returns the checksum for the pod annotation."""
    theme = _theme_files()
    blacklist = {BLACKLIST_NAME: _blacklist()}
    jar_name, jar = _apple_provider()
    providers = {jar_name: jar}

    kube.apply(_config_map("keycloak-theme", namespace, theme))
    kube.apply(_config_map("keycloak-password-blacklist", namespace, blacklist))
    kube.apply(_config_map("keycloak-providers", namespace, providers, binary=True))

    digest = hashlib.sha256()
    for group in (theme, blacklist, providers):
        for key in sorted(group):
            digest.update(key.encode())
            digest.update(group[key])
    print(f"  configmaps keycloak-theme ({len(theme)} files), keycloak-password-blacklist "
          f"({blacklist[BLACKLIST_NAME].count(b'\n')} entries), keycloak-providers ({jar_name})")
    return digest.hexdigest()[:16]
