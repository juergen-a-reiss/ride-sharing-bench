#!/bin/sh
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2
# Writes the runtime configuration (src/config/runtimeConfig.ts) from env vars at
# container start — the nginx image runs every *.sh in /docker-entrypoint.d/ first.
#
#   OIDC_AUTHORITY  (required) issuer URL as the browser reaches it,
#                   e.g. https://login.example.org/realms/ride-sharing-bench
#   OIDC_CLIENT_ID  (optional, default "ride-sharing-bench")
set -eu

if [ -z "${OIDC_AUTHORITY:-}" ]; then
  echo "ride-sharing-bench-web: OIDC_AUTHORITY is not set — login will not work" >&2
fi

# Minimal JS string escaping (backslash, double quote).
escape() {
  printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

cat > /usr/share/nginx/html/config.js <<CONFIG
window.__RIDE_SHARING_BENCH_CONFIG__ = {
  oidcAuthority: "$(escape "${OIDC_AUTHORITY:-}")",
  oidcClientId: "$(escape "${OIDC_CLIENT_ID:-ride-sharing-bench}")",
}
CONFIG
