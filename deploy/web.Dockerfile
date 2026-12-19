# syntax=docker/dockerfile:1
# Copyright 2026 Stanislav Makarov and contributors
# SPDX-License-Identifier: AGPL-3.0-only
#
# The SPA for the compose stack. Build context: repository root (docker build -f deploy/web.Dockerfile .)
#
# Build stage: the same Node.js major version as CI; npm ci installs exactly the lockfile.
FROM node:22.24.0-alpine AS build
WORKDIR /src/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
# Tests and the type check read the shared contracts from api/.
COPY api /src/api
RUN npm run build

# Runtime stage: static files only, served by nginx as a non-root user on port 8080.
FROM nginxinc/nginx-unprivileged:1.30.6-alpine
COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY deploy/nginx-spa-security-headers.conf /etc/nginx/includes/spa-security-headers.conf
COPY --from=build /src/frontend/dist /usr/share/nginx/html
COPY LICENSE /usr/share/licenses/editorial-lab/LICENSE
EXPOSE 8080
