#!/usr/bin/env python3
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
"""Saves the benches of the dev environment to development/data/mongodump/ (mongodump; in
git), from where setup-environment.py restores them into a fresh environment.

    python3 development/dump-benches.py

Run it after adding or editing benches you want to keep, then commit the dump.
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from devlib import config, mongotools  # noqa: E402


def main() -> None:
    benches = mongotools.count("benches")
    mongotools.dump("benches", config.BENCH_DUMP_DIR)
    print(f"Dumped {benches} benches to {config.BENCH_DUMP_DIR / config.MONGODB_DATABASE}")


if __name__ == "__main__":
    main()
