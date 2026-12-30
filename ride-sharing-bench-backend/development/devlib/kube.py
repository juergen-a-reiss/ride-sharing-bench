# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Minimal Kubernetes client on top of the plain HTTP API (requests), no kubectl.

Reads the kube config the same way kubectl does ($KUBECONFIG or ~/.kube/config), supports
client certificates and bearer tokens (file or inline *-data variants), and offers just
what the dev scripts need: server-side apply, get/patch/delete and readiness waits.
"""
import atexit
import base64
import json
import os
import tempfile
import time
from pathlib import Path
from typing import Any, Callable

import requests
import yaml

FIELD_MANAGER = "ride-sharing-bench-dev"


class KubeError(RuntimeError):
    pass


def _materialize(entry: dict, file_key: str, data_key: str) -> str | None:
    """Returns a file path for a kubeconfig entry given either as path or inline base64."""
    if entry.get(file_key):
        return os.path.expanduser(entry[file_key])
    if entry.get(data_key):
        handle = tempfile.NamedTemporaryFile(delete=False, suffix=".pem")
        handle.write(base64.b64decode(entry[data_key]))
        handle.close()
        os.chmod(handle.name, 0o600)
        atexit.register(lambda: os.path.exists(handle.name) and os.remove(handle.name))
        return handle.name
    return None


class Kube:
    def __init__(self, required_context: str):
        config_path = Path(os.environ.get("KUBECONFIG", "~/.kube/config").split(os.pathsep)[0]).expanduser()
        if not config_path.exists():
            raise KubeError(f"No kube config at {config_path} — is minikube set up?")
        config = yaml.safe_load(config_path.read_text())

        self.context = config.get("current-context")
        if self.context != required_context:
            raise KubeError(
                f"Current kube context is '{self.context}', expected '{required_context}'. "
                f"Refusing to touch any other cluster (run 'minikube start' or switch contexts)."
            )
        context = next(c["context"] for c in config["contexts"] if c["name"] == self.context)
        cluster = next(c["cluster"] for c in config["clusters"] if c["name"] == context["cluster"])
        user = next(u["user"] for u in config["users"] if u["name"] == context["user"])

        self.server = cluster["server"].rstrip("/")
        self.session = requests.Session()
        self.session.verify = _materialize(cluster, "certificate-authority", "certificate-authority-data") or True
        cert = _materialize(user, "client-certificate", "client-certificate-data")
        key = _materialize(user, "client-key", "client-key-data")
        if cert and key:
            self.session.cert = (cert, key)
        if user.get("token"):
            self.session.headers["Authorization"] = f"Bearer {user['token']}"
        self._discovery: dict[str, list[dict]] = {}

    # --- low level -------------------------------------------------------------------

    def request(self, method: str, path: str, expected: tuple[int, ...] = (200, 201), **kwargs) -> requests.Response:
        response = self.session.request(method, f"{self.server}{path}", timeout=30, **kwargs)
        if response.status_code not in expected:
            raise KubeError(f"{method} {path} -> {response.status_code}: {response.text[:500]}")
        return response

    def _resources(self, api_version: str) -> list[dict]:
        if api_version not in self._discovery:
            path = "/api/v1" if api_version == "v1" else f"/apis/{api_version}"
            self._discovery[api_version] = self.request("GET", path).json()["resources"]
        return self._discovery[api_version]

    def path(self, api_version: str, kind: str, name: str | None = None, namespace: str | None = None) -> str:
        """Resolves the REST path of a resource via API discovery (works for any kind)."""
        resource = next(
            (r for r in self._resources(api_version) if r["kind"] == kind and "/" not in r["name"]), None
        )
        if resource is None:
            raise KubeError(f"Unknown kind {kind} in {api_version}")
        base = "/api/v1" if api_version == "v1" else f"/apis/{api_version}"
        if resource["namespaced"]:
            if not namespace:
                raise KubeError(f"{kind} {name} needs a namespace")
            base += f"/namespaces/{namespace}"
        base += f"/{resource['name']}"
        return f"{base}/{name}" if name else base

    # --- high level ------------------------------------------------------------------

    def apply(self, obj: dict) -> None:
        """Server-side apply: create or converge one object, idempotently."""
        meta = obj["metadata"]
        path = self.path(obj["apiVersion"], obj["kind"], meta["name"], meta.get("namespace"))
        self.request(
            "PATCH",
            path,
            params={"fieldManager": FIELD_MANAGER, "force": "true"},
            headers={"Content-Type": "application/apply-patch+yaml"},
            data=json.dumps(obj),  # JSON is valid YAML
        )

    def apply_yaml(self, text: str) -> list[str]:
        applied = []
        for obj in yaml.safe_load_all(text):
            if obj:
                self.apply(obj)
                applied.append(f"{obj['kind']}/{obj['metadata']['name']}")
        return applied

    def get(self, api_version: str, kind: str, name: str, namespace: str | None = None) -> dict | None:
        response = self.request("GET", self.path(api_version, kind, name, namespace), expected=(200, 404))
        return response.json() if response.status_code == 200 else None

    def patch(self, api_version: str, kind: str, name: str, namespace: str | None, body: Any,
              patch_type: str = "strategic-merge-patch") -> dict:
        return self.request(
            "PATCH",
            self.path(api_version, kind, name, namespace),
            headers={"Content-Type": f"application/{patch_type}+json"},
            data=json.dumps(body),
        ).json()

    def delete(self, api_version: str, kind: str, name: str, namespace: str | None = None) -> bool:
        """Returns False if it didn't exist."""
        response = self.request(
            "DELETE",
            self.path(api_version, kind, name, namespace),
            expected=(200, 202, 404),
            json={"propagationPolicy": "Foreground"},
        )
        return response.status_code != 404

    # --- waiting ---------------------------------------------------------------------

    @staticmethod
    def wait_for(description: str, check: Callable[[], bool], timeout: int = 300, interval: float = 3) -> None:
        print(f"  waiting for {description} ", end="", flush=True)
        deadline = time.monotonic() + timeout
        while True:
            try:
                if check():
                    print(" ok")
                    return
            except (KubeError, requests.RequestException):
                pass  # not there yet
            if time.monotonic() > deadline:
                print(" TIMEOUT")
                raise KubeError(f"Timed out after {timeout}s waiting for {description}")
            print(".", end="", flush=True)
            time.sleep(interval)

    def wait_ready(self, kind: str, name: str, namespace: str, timeout: int = 300) -> None:
        """Deployment / StatefulSet rolled out completely and all replicas ready."""

        def ready() -> bool:
            obj = self.get("apps/v1", kind, name, namespace)
            if not obj:
                return False
            spec_replicas = obj["spec"].get("replicas", 1)
            status = obj.get("status", {})
            return (
                status.get("observedGeneration", 0) >= obj["metadata"]["generation"]
                and status.get("updatedReplicas", 0) == spec_replicas
                and status.get("readyReplicas", 0) == spec_replicas
                and status.get("replicas", 0) == spec_replicas  # no old pods left
            )

        self.wait_for(f"{kind.lower()}/{name}", ready, timeout)
