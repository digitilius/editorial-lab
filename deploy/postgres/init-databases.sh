#!/bin/bash
# Copyright 2026 Stanislav Makarov and contributors
# SPDX-License-Identifier: AGPL-3.0-only
#
# Runs once on first PostgreSQL data directory initialization (empty volume).
# Creates application roles and databases for Editorial Lab, Flowable, and Flowset Control.

set -euo pipefail

require_nonempty() {
  local name="$1"
  local value="${!name:-}"
  if [ -z "$value" ]; then
    echo "Missing or empty required environment variable: $name" >&2
    exit 1
  fi
}

require_nonempty EDITLAB_DB_PASSWORD
require_nonempty FLOWABLE_DB_PASSWORD
require_nonempty FLOWSET_DB_PASSWORD

psql -v ON_ERROR_STOP=1 \
  -v editlab_pw="$EDITLAB_DB_PASSWORD" \
  -v flowable_pw="$FLOWABLE_DB_PASSWORD" \
  -v flowset_pw="$FLOWSET_DB_PASSWORD" \
  --username "${POSTGRES_USER}" --dbname "${POSTGRES_DB}" <<-'EOSQL'
  CREATE USER editlab WITH PASSWORD :'editlab_pw';
  CREATE DATABASE editlab OWNER editlab;
  CREATE USER flowable WITH PASSWORD :'flowable_pw';
  CREATE DATABASE flowable OWNER flowable;
  CREATE USER flowsetcontrol WITH PASSWORD :'flowset_pw';
  CREATE DATABASE flowsetcontrol OWNER flowsetcontrol;
EOSQL