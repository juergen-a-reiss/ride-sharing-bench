# CLAUDE.md

Guidance for Claude Code when working in `ride-sharing-bench-osm`.

Ansible project that runs Overpass, Nominatim and OSRM in minikube on a separate server
(see README.md). Run from this directory: `ansible-playbook site.yml` (inventory from
`inventory/hosts.yml`, git-ignored).

## Rules

- Never put host names, IP addresses, user names or other details of the user's network
  into tracked files — they belong in `inventory/hosts.yml` (git-ignored). Tracked files
  only contain the example inventory with placeholders (192.0.2.x, "youruser").
- Kubernetes objects are applied with `kubernetes.core` (Kubernetes HTTP API via the
  Python client on the server), never with kubectl in tasks. Context = the minikube profile.
- Imports run strictly one after the other (RAM). Every role waits for its import.
- Images are pinned to exact versions in `group_vars/all.yml`.
- Templates contain shell scripts: wrap them in `{% raw %}` when they use `{#`
  (e.g. bash `${#array[@]}`), and pass values via `env`, not by templating into scripts.
- Every role must stay idempotent: re-running `site.yml` changes nothing when nothing changed.

## Checks

```bash
ansible-playbook --syntax-check site.yml reset.yml delete.yml
```

Templates can be rendered locally (template module on localhost with `group_vars/all.yml`)
and parsed with `yaml.safe_load_all` to catch YAML / Jinja errors without a server.

## Licence

EUPL-1.2 (`LICENSE`). Every new source file starts with `Copyright 2026 Dr. Juergen A. Reiss`
and `SPDX-License-Identifier: EUPL-1.2` (in the file's comment syntax). Third-party files
(e.g. the Gradle wrapper) keep their own licence. Contributions need a CLA (`../CONTRIBUTING.md`).
