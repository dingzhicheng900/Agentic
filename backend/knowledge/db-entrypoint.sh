#!/bin/sh
set -eu
dir=/var/lib/postgresql/data
if [ ! -s "$dir/PG_VERSION" ]; then
    printf '%s\n' "$POSTGRES_PASSWORD" | initdb -D "$dir" -E UTF8 --auth-local=trust --auth-host=scram-sha-256 --pwfile=/dev/stdin
    echo 'host all all 0.0.0.0/0 scram-sha-256' >> "$dir/pg_hba.conf"
    pg_ctl -D "$dir" -o "-h ''" -w start
    createdb "$POSTGRES_DB"
    pg_ctl -D "$dir" -m fast -w stop
fi
unset POSTGRES_PASSWORD
exec postgres -D "$dir" -h 0.0.0.0
