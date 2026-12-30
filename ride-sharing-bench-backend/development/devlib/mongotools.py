# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""mongodump / mongorestore / mongosh against the minikube MongoDB — from the official image
(same version as the server), so nothing needs to be installed on this machine but Docker.
The MongoDB host name is pinned to minikube's IP: works before /etc/hosts is set up.
"""
import os
import subprocess
from pathlib import Path

from devlib import config
from devlib.resolve import minikube_ip

IMAGE = "mongo:7.0"  # = k8s/mongodb.yaml
_OPTIONS = "replicaSet=rs0&directConnection=true"
URI = f"mongodb://{config.MONGODB_HOST}:27017/{config.MONGODB_DATABASE}?{_OPTIONS}"
# Without a database: mongodump/-restore then use the <database>/<collection>.bson layout
# (with one in the URI, mongorestore skips the database folder of a dump).
_SERVER_URI = f"mongodb://{config.MONGODB_HOST}:27017/?{_OPTIONS}"


def _run(args: list[str], mount: Path | None = None, capture: bool = False) -> str:
    command = ["docker", "run", "--rm", "--network", "host", "--add-host", f"{config.MONGODB_HOST}:{minikube_ip()}"]
    if mount is not None:
        mount.mkdir(parents=True, exist_ok=True)
        # As this user: the dump files belong to the developer, not root.
        command += ["--user", f"{os.getuid()}:{os.getgid()}", "-v", f"{mount}:/dump"]
    result = subprocess.run(command + [IMAGE, *args], check=True, text=True, capture_output=capture)
    return result.stdout if capture else ""


def count(collection: str) -> int:
    return int(_run(["mongosh", "--quiet", URI, "--eval", f"db.getCollection('{collection}').countDocuments()"], capture=True).strip())


def dump(collection: str, out_dir: Path) -> None:
    """Writes <out_dir>/<database>/<collection>.bson + .metadata.json (replacing an older dump)."""
    _run(["mongodump", "--quiet", "--uri", _SERVER_URI, "--db", config.MONGODB_DATABASE, "--collection", collection, "--out", "/dump"],
         mount=out_dir)


def restore(collection: str, dump_dir: Path) -> None:
    """Restores one collection of a dump into the (empty) collection; existing ids stay untouched."""
    _run(["mongorestore", "--quiet", "--uri", _SERVER_URI, "--nsInclude", f"{config.MONGODB_DATABASE}.{collection}", "/dump"],
         mount=dump_dir)
