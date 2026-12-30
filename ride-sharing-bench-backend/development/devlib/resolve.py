# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Resolve the dev host names to the minikube IP inside this Python process only.

Lets the scripts use the real public URLs (TLS verified against the dev CA, same issuer
as every other client) before anybody has edited /etc/hosts — like curl's --resolve.
"""
import subprocess

import urllib3.util.connection as urllib3_connection

_pinned: dict[str, str] = {}
_original_create_connection = urllib3_connection.create_connection


def _create_connection(address, *args, **kwargs):
    host, port = address
    return _original_create_connection((_pinned.get(host, host), port), *args, **kwargs)


urllib3_connection.create_connection = _create_connection


def minikube_ip() -> str:
    return subprocess.run(["minikube", "ip"], check=True, capture_output=True, text=True).stdout.strip()


def pin(hosts: list[str], ip: str) -> None:
    for host in hosts:
        _pinned[host] = ip
