# syntax=docker/dockerfile:1
# Copyright 2026 Dr. Juergen A. Reiss
# SPDX-License-Identifier: EUPL-1.2

# dist/ is static files, so the build runs natively on the CI runner even for multi-arch.
FROM --platform=$BUILDPLATFORM node:24-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

FROM nginxinc/nginx-unprivileged:alpine
# Owned by the unprivileged nginx user (101), so the entrypoint can write config.js.
COPY --from=build --chown=101:101 /app/dist /usr/share/nginx/html
COPY nginx.conf /etc/nginx/conf.d/default.conf
# Generates /config.js from OIDC_AUTHORITY / OIDC_CLIENT_ID at container start.
COPY --chmod=755 docker-entrypoint.d/40-ride-sharing-bench-config.sh /docker-entrypoint.d/
EXPOSE 8080
