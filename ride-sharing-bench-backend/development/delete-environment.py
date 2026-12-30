#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Deletes the development environment completely: the namespace "ride-sharing-bench" with
all workloads and volumes (all data is gone), plus this project's TCP passthrough entries
on the shared minikube ingress controller. minikube itself and other namespaces (e.g.
cdrm's) are left alone. The dev certificates in certs/ are kept unless --certs is given
(then you need to re-import the new CA into the browser after the next setup).

Usage: python3 development/delete-environment.py [--yes] [--certs]
"""
import shutil
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from devlib import config  # noqa: E402
from devlib.kube import Kube, KubeError  # noqa: E402

INGRESS_NS = "ingress-nginx"
INGRESS_CONTROLLER = "ingress-nginx-controller"


def remove_tcp_services(kube: Kube) -> None:
    configmap = kube.get("v1", "ConfigMap", "tcp-services", INGRESS_NS)
    if configmap:
        ours = [port for port, target in (configmap.get("data") or {}).items()
                if target.startswith(f"{config.NAMESPACE}/")]
        if ours:
            kube.patch("v1", "ConfigMap", "tcp-services", INGRESS_NS,
                       {"data": {port: None for port in ours}}, patch_type="merge-patch")
            print(f"  removed TCP passthrough for port(s) {', '.join(ours)}")

    deployment = kube.get("apps/v1", "Deployment", INGRESS_CONTROLLER, INGRESS_NS)
    if deployment:
        container = deployment["spec"]["template"]["spec"]["containers"][0]
        ours = [p for p in container.get("ports", []) if p.get("hostPort") in config.TCP_SERVICES]
        if ours:
            kube.patch("apps/v1", "Deployment", INGRESS_CONTROLLER, INGRESS_NS, {
                "spec": {"template": {"spec": {"containers": [{
                    "name": container["name"],
                    "ports": [{"containerPort": p["containerPort"], "$patch": "delete"} for p in ours],
                }]}}}
            })
            print(f"  unpublished port(s) {[p['containerPort'] for p in ours]} on the ingress controller")


def main() -> None:
    kube = Kube(config.KUBE_CONTEXT)
    if "--yes" not in sys.argv:
        answer = input(f"Delete namespace '{config.NAMESPACE}' in {kube.server} with ALL data? [y/N] ")
        if answer.strip().lower() not in ("y", "yes"):
            print("Aborted.")
            return

    remove_tcp_services(kube)
    if kube.delete("v1", "Namespace", config.NAMESPACE):
        kube.wait_for(f"namespace {config.NAMESPACE} to be gone",
                      lambda: kube.get("v1", "Namespace", config.NAMESPACE) is None, timeout=300)
    else:
        print(f"  namespace {config.NAMESPACE} did not exist")

    if "--certs" in sys.argv and config.CERT_DIR.exists():
        shutil.rmtree(config.CERT_DIR)
        print(f"  deleted {config.CERT_DIR}")
    print("Done.")


if __name__ == "__main__":
    try:
        main()
    except KubeError as error:
        print(f"ERROR: {error}", file=sys.stderr)
        sys.exit(1)
