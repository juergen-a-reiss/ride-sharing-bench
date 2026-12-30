#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Sets up (or converges) the complete local development environment in minikube.

Everything the backend needs runs in the namespace "ride-sharing-bench" — Keycloak with its
Postgres, MongoDB — and is reachable from the host via the minikube ingress under
<service>.<DEV_DOMAIN>, so the backend itself can run in IntelliJ on port 8080.

Uses the Kubernetes HTTP API directly (devlib/kube.py), no kubectl. Idempotent: re-run it
any time, e.g. after a `minikube start` or after changing a manifest.

Usage: python3 development/setup-environment.py [--recreate-realm]
       --recreate-realm: delete the Keycloak realm (all users!) and set it up afresh
"""
import json
import socket
import string
import subprocess
import sys
from pathlib import Path

import requests

sys.path.insert(0, str(Path(__file__).resolve().parent))
from devlib import config, mongotools  # noqa: E402
from devlib.certs import ensure_certificates  # noqa: E402
from devlib.resolve import minikube_ip  # noqa: E402
from devlib.kube import Kube, KubeError  # noqa: E402
from keycloak import assets as keycloak_assets  # noqa: E402
from keycloak import configure_keycloak  # noqa: E402

INGRESS_NS = "ingress-nginx"
INGRESS_CONTROLLER = "ingress-nginx-controller"


def step(title: str) -> None:
    print(f"\n==> {title}")


def ensure_ingress_addon(kube: Kube) -> None:
    step("Ingress controller")
    if kube.get("apps/v1", "Deployment", INGRESS_CONTROLLER, INGRESS_NS) is None:
        print("  enabling the minikube ingress addon")
        subprocess.run(["minikube", "addons", "enable", "ingress"], check=True)
    kube.wait_ready("Deployment", INGRESS_CONTROLLER, INGRESS_NS)


def expose_tcp_services(kube: Kube) -> None:
    """ingress-nginx forwards raw TCP ports listed in its tcp-services ConfigMap; the
    controller pod must additionally publish each port on the minikube node (hostPort)."""
    step("TCP passthrough on the ingress controller")
    wanted = {str(port): f"{config.NAMESPACE}/{target}" for port, target in config.TCP_SERVICES.items()}
    if kube.get("v1", "ConfigMap", "tcp-services", INGRESS_NS) is None:
        kube.apply({"apiVersion": "v1", "kind": "ConfigMap",
                    "metadata": {"name": "tcp-services", "namespace": INGRESS_NS}})
    kube.patch("v1", "ConfigMap", "tcp-services", INGRESS_NS, {"data": wanted}, patch_type="merge-patch")

    deployment = kube.get("apps/v1", "Deployment", INGRESS_CONTROLLER, INGRESS_NS)
    container = deployment["spec"]["template"]["spec"]["containers"][0]
    if not any(arg.startswith("--tcp-services-configmap") for arg in container.get("args", [])):
        raise KubeError("ingress-nginx controller runs without --tcp-services-configmap")
    published = {p.get("hostPort") for p in container.get("ports", [])}
    missing = [port for port in config.TCP_SERVICES if port not in published]
    if missing:
        # Strategic merge patch: list entries merge by containerPort, existing ports stay.
        kube.patch("apps/v1", "Deployment", INGRESS_CONTROLLER, INGRESS_NS, {
            "spec": {"template": {"spec": {"containers": [{
                "name": container["name"],
                "ports": [{"name": f"tcp-{p}", "containerPort": p, "hostPort": p, "protocol": "TCP"} for p in missing],
            }]}}}
        })
        print(f"  published port(s) {missing} on the controller (it restarts once)")
        kube.wait_ready("Deployment", INGRESS_CONTROLLER, INGRESS_NS)
    for port, target in wanted.items():
        print(f"  {port} -> {target}")


def apply_manifests(kube: Kube, tls_crt: Path, tls_key: Path) -> None:
    step(f"Workloads in namespace {config.NAMESPACE}")
    variables = {"NAMESPACE": config.NAMESPACE, "DOMAIN": config.DOMAIN,
                 "KEYCLOAK_THEME_ITEMS": json.dumps(keycloak_assets.theme_items())}
    for manifest in config.MANIFESTS:
        if manifest == "keycloak.yaml":
            # Theme, password blacklist, provider jars: before Keycloak, which mounts them.
            variables["KEYCLOAK_ASSETS_CHECKSUM"] = keycloak_assets.publish(kube, config.NAMESPACE)
        text = string.Template((config.K8S_DIR / manifest).read_text()).substitute(variables)
        print(f"  {manifest}: {', '.join(kube.apply_yaml(text))}")
        if manifest == "namespace.yaml":
            # An Ingress can only use a TLS secret from its own namespace.
            kube.apply({
                "apiVersion": "v1", "kind": "Secret", "type": "kubernetes.io/tls",
                "metadata": {"name": config.TLS_SECRET, "namespace": config.NAMESPACE},
                "stringData": {"tls.crt": tls_crt.read_text(), "tls.key": tls_key.read_text()},
            })
            print(f"  secret/{config.TLS_SECRET}")


def wait_for_workloads(kube: Kube) -> None:
    step("Waiting for workloads (first start pulls images, may take a few minutes)")
    kube.wait_ready("StatefulSet", "postgres", config.NAMESPACE)
    kube.wait_ready("StatefulSet", "mongodb", config.NAMESPACE)
    kube.wait_ready("Deployment", "mailpit", config.NAMESPACE)
    kube.wait_ready("Deployment", "keycloak", config.NAMESPACE, timeout=600)


def restore_benches() -> None:
    """A fresh environment gets the benches from the dump in git (data/mongodump); an
    environment that already has benches is left alone."""
    step("Bench data")
    dump = config.BENCH_DUMP_DIR / config.MONGODB_DATABASE / "benches.bson"
    if not dump.exists():
        print(f"  no dump at {dump} — skipped")
        return
    existing = mongotools.count("benches")
    if existing:
        print(f"  {existing} benches present — dump not restored")
        return
    mongotools.restore("benches", config.BENCH_DUMP_DIR)
    print(f"  restored {mongotools.count('benches')} benches from {dump.parent}")


def check_from_host(ca_crt: Path) -> bool:
    """End-to-end check through the ingress — only possible once the names resolve."""
    step("Checking access from this machine")
    ip = minikube_ip()
    all_ok = True
    for host in config.HOSTS:
        try:
            resolved = socket.gethostbyname(host)
        except OSError:
            resolved = None
        if resolved != ip:
            print(f"  {host}: resolves to {resolved or 'nothing'}, expected {ip}")
            all_ok = False
    if not all_ok:
        return False
    url = f"https://{config.KEYCLOAK_HOST}/realms/{configure_keycloak.REALM}/.well-known/openid-configuration"
    issuer = requests.get(url, verify=str(ca_crt), timeout=10).json()["issuer"]
    print(f"  keycloak ok, issuer {issuer}")
    with socket.create_connection((config.MONGODB_HOST, 27017), timeout=5):
        print(f"  mongodb ok, {config.MONGODB_HOST}:27017 accepts connections")
    return True


def main() -> None:
    kube = Kube(config.KUBE_CONTEXT)
    print(f"Cluster {kube.server} (context {kube.context}), domain {config.DOMAIN}")

    ensure_ingress_addon(kube)
    step("Certificates")
    ca_crt, tls_crt, tls_key = ensure_certificates(config.CERT_DIR, config.DOMAIN)
    print(f"  {ca_crt}")
    apply_manifests(kube, tls_crt, tls_key)
    expose_tcp_services(kube)
    wait_for_workloads(kube)
    restore_benches()
    step("Keycloak realm, client, roles, users")
    configure_keycloak.configure(kube, recreate="--recreate-realm" in sys.argv[1:])

    reachable = check_from_host(ca_crt)

    print("\n==> Done")
    if not reachable:
        print("\nAdd this line to /etc/hosts (re-check after 'minikube delete' — the IP can change):\n")
        print(f"  {minikube_ip()} {' '.join(config.HOSTS)}\n")
        print("then re-run this script to verify.")
    print(f"""
  Keycloak admin   https://{config.KEYCLOAK_HOST}/admin/  (admin / admin)
  Mails (Mailpit)  https://{config.MAIL_HOST}/
  Realm            https://{config.KEYCLOAK_HOST}/realms/{configure_keycloak.REALM}
  MongoDB          mongodb://{config.MONGODB_HOST}:27017/ride-sharing-bench?replicaSet=rs0&directConnection=true

  Browser trust (once): import {ca_crt} as a certificate authority.
  Backend: run with profile "dev" in IntelliJ — application-dev.yaml already points here.""")


if __name__ == "__main__":
    try:
        main()
    except (KubeError, RuntimeError, requests.RequestException, subprocess.CalledProcessError) as error:
        print(f"\nERROR: {error}", file=sys.stderr)
        sys.exit(1)
