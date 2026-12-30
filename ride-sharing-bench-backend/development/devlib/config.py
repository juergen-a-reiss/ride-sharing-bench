# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Settings of the local development environment, in one place.

Override DEV_DOMAIN in development/local.env (git-ignored, see local.env.example) or as an
environment variable.
"""
import os
from pathlib import Path

DEV_DIR = Path(__file__).resolve().parent.parent
K8S_DIR = DEV_DIR / "k8s"
CERT_DIR = DEV_DIR / "certs"


def _read_local_env() -> dict[str, str]:
    env_file = DEV_DIR / "local.env"
    values: dict[str, str] = {}
    if env_file.exists():
        for line in env_file.read_text().splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                key, _, value = line.partition("=")
                values[key.strip()] = value.strip().strip('"').strip("'")
    return values


_local = _read_local_env()


def setting(name: str, default: str) -> str:
    return os.environ.get(name) or _local.get(name) or default


# The only kube context these scripts will ever touch — a safety net against
# accidentally applying dev manifests (or deleting a namespace) in a real cluster.
KUBE_CONTEXT = setting("KUBE_CONTEXT", "minikube")
NAMESPACE = "ride-sharing-bench"
DOMAIN = setting("DEV_DOMAIN", "ride-sharing-bench.juergenareiss.dev")

# <service>.<domain> for everything reachable from the host.
# Public, product-neutral name for the identity provider (like login.example.com).
KEYCLOAK_HOST = f"login.{DOMAIN}"
MONGODB_HOST = f"mongodb.{DOMAIN}"
MONGODB_DATABASE = "ride-sharing-bench"
# Bench data for a fresh environment: a mongodump of the benches collection (in git).
DATA_DIR = DEV_DIR / "data"
BENCH_DUMP_DIR = DATA_DIR / "mongodump"
# Mailpit: the mails Keycloak sends (verification, password reset), web UI + API.
MAIL_HOST = f"mail.{DOMAIN}"
HOSTS = [KEYCLOAK_HOST, MONGODB_HOST, MAIL_HOST]

# Non-HTTP services, exposed through ingress-nginx's TCP passthrough:
# port on the ingress controller -> "<service>:<port>" in NAMESPACE.
# Add Kafka & co. here later.
TCP_SERVICES = {
    27017: "mongodb:27017",
}

# Order matters only for readability of the output; the API server sorts out the rest.
MANIFESTS = ["namespace.yaml", "postgres.yaml", "mailpit.yaml", "keycloak.yaml", "mongodb.yaml", "ingress.yaml"]

TLS_SECRET = "dev-ingress-tls"
