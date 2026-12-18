#!/bin/sh
(
set -eu
psql -v ON_ERROR_STOP=1 -U postgres -d mero <<'SQL'
\getenv app_password MERO_PASSWORD
CREATE ROLE mero LOGIN PASSWORD :'app_password';
GRANT CONNECT ON DATABASE mero TO mero;
GRANT USAGE, CREATE ON SCHEMA public TO mero;
SQL
)
