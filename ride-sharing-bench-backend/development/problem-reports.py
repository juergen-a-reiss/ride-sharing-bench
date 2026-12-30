#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Read the problem reports users sent from the app (as bench-admin, through the API).

    python3 development/problem-reports.py                 # the newest reports
    python3 development/problem-reports.py <id>            # one report with all diagnostics (JSON)
    python3 development/problem-reports.py --api http://localhost:8081 ...   # another backend

The reports may contain personal data (a home location, if the user agreed): don't copy
them into tickets or chats as a whole.
"""
import json
import sys
import urllib.request
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent / "import"))
from benchimport import login  # noqa: E402


def main(args: list[str]) -> None:
    api = "http://localhost:8080"
    if args[:1] == ["--api"]:
        api, args = args[1].rstrip("/"), args[2:]
    token = login()  # bench-admin

    def get(path: str):
        request = urllib.request.Request(f"{api}/api/v1/problem-reports{path}", headers={"Authorization": f"Bearer {token}"})
        with urllib.request.urlopen(request, timeout=30) as response:
            return json.loads(response.read())

    if args:
        print(json.dumps(get(f"/{args[0]}"), indent=2, ensure_ascii=False))
        return
    reports = get("")
    if not reports:
        print("No problem reports.")
    for r in reports:
        first_line = r["description"].splitlines()[0][:70]
        location = " +location" if r["includesLocation"] else ""
        print(f"{r['createdAt'][:19]}  {r['id']}  {r['category']:<7} {r['reporterName']:<12} {r['platform'] or '-'}{location}  {first_line}")


if __name__ == "__main__":
    main(sys.argv[1:])
