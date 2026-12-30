# ride-sharing-bench-osm

Our own OpenStreetMap services for development — instead of the public servers:

| Service | What for | URL |
|---|---|---|
| **Overpass** | place catalogue (bench targets), OSM queries | `https://osm.<dev domain>/overpass/api/interpreter` |
| **Nominatim** | geocoding (address / bus stop → coordinates), later address search in the apps | `https://osm.<dev domain>/nominatim/search?q=…&format=json` |
| **OSRM** | road routing (replaces the straight-line corridor) | `https://osm.<dev domain>/osrm/route/v1/driving/<lon>,<lat>;<lon>,<lat>` |

They run as containers in **minikube on a separate server** in your network (not in the
dev minikube on your workstation), set up by Ansible from your workstation over SSH.
Data comes from [Geofabrik](https://download.geofabrik.de) extracts; several regions are
merged into one. Default: **Bavaria** (`europe/germany/bayern`).

## Requirements

**Server:** Debian with Docker (minikube is installed by the playbook if missing), SSD with enough space
(Bavaria, measured: ~30 GB in total — Overpass 8 GB, Nominatim 19 GB, OSRM 1.6 GB, extract 0.8 GB; Germany: roughly 5–6×), RAM ≥ 24 GB for minikube. The SSH user
must be in the `docker` group and may use `sudo` (only to install minikube and `python3-kubernetes`).

**Workstation:** Ansible ≥ 2.16, SSH access to the server with your key.

```bash
ssh-copy-id <user>@<server>                       # once
cd ride-sharing-bench-osm
ansible-galaxy collection install -r requirements.yml
cp inventory/hosts.example.yml inventory/hosts.yml  # git-ignored: your server's address and user
```

## Usage

```bash
ansible-playbook site.yml            # everything; idempotent, re-run any time
ansible-playbook site.yml -K         # if sudo on the server needs a password
ansible-playbook site.yml --tags nominatim
ansible-playbook reset.yml -e service=nominatim   # throw away data -> next run imports again
ansible-playbook delete.yml                       # remove the services (data stays)
ansible-playbook delete.yml -e wipe_data=true     # ... and the data
```

What `site.yml` does, in this order — the imports run **one after the other**, the
server's RAM isn't enough for them side by side:

1. **minikube** — creates/starts the profile (docker driver, `--ports=80:80,443:443`
   so the ingress is reachable from the network), enables the ingress addon, checks disk space.
2. **base** — namespace `ride-sharing-bench-osm`, storage (hostPath volumes in the minikube
   node under `/var/lib/ride-sharing-bench-osm`, i.e. in the host's docker root directory),
   the TLS certificate and the ingress for `osm.<dev domain>`.
3. **data** — a Job downloads the selected extracts (MD5-checked) and merges them
   (`osmium merge`). Skipped when the regions didn't change.
4. **overpass** — imports on first start, then serves (no history, no areas, no updates).
5. **nominatim** — imports on first start, then serves.

Bavaria on a Ryzen 7 5800H / NVMe: Overpass ~50 min, Nominatim ~35 min, OSRM ~4 min.
The server must not go to sleep during the imports (desktop power management!) —
they'd stall and continue only after waking up.
6. **osrm** — a Job prepares the routing graph (car profile, MLD), then `osrm-routed` serves.

Changing `osm_regions` (in `inventory/hosts.yml` or `-e`) re-imports every service
automatically on the next run. There are no automatic updates yet: to refresh the data,
`reset.yml -e service=source` and run `site.yml` again.

Settings and sizes: `group_vars/all.yml` (regions, image versions, memory limits, timeouts).

## Reaching the services

On your workstation, add the server to `/etc/hosts` (the certificate is the dev CA's
wildcard certificate from `ride-sharing-bench-backend/development/certs/`, which your
browser / JVM already trusts if you set up the dev environment):

```
<server IP>  osm.ride-sharing-bench.juergenareiss.dev
```

```bash
curl https://osm.ride-sharing-bench.juergenareiss.dev/nominatim/status
curl https://osm.ride-sharing-bench.juergenareiss.dev/overpass/api/status
curl "https://osm.ride-sharing-bench.juergenareiss.dev/osrm/route/v1/driving/10.52,50.03;10.47,50.08"
```

The services have **no authentication** — fine in a home network, never expose them to the internet.

## Troubleshooting (on the server)

```bash
kubectl -n ride-sharing-bench-osm get pods
kubectl -n ride-sharing-bench-osm logs deploy/nominatim -f      # import progress
minikube ssh -- df -h /var                                   # space inside the node
```

Data licence: © OpenStreetMap contributors, ODbL. Applications showing data from these
services must attribute OpenStreetMap.

## Licence

Copyright 2026 Dr. Juergen A. Reiss

Licensed under the [European Union Public Licence (EUPL) v. 1.2](LICENSE) (`SPDX-License-Identifier: EUPL-1.2`).
The EUPL is a copyleft licence: you may use, change and share the software, but modified
versions you distribute — or make available to others over a network — must be published
under the EUPL (or one of the compatible licences listed in its appendix) as well. The
licence is legally valid in all official EU languages; translations, including German, are
available at <https://interoperable-europe.ec.europa.eu/collection/eupl/eupl-text-eupl-12>.

The OpenStreetMap data these services import and serve is not covered by it: see the data licence above.

Contributions: see [CONTRIBUTING.md](../CONTRIBUTING.md).
