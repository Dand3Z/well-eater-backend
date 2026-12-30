#!/bin/sh
# Loads a downloaded backup into a disposable database in Docker and shows what is in it.
# Usage: sh deploy/check-backup.sh FILE.sql.gz
set -eu

[ $# -eq 1 ] && [ -f "$1" ] || { echo "Usage: sh deploy/check-backup.sh FILE.sql.gz" >&2; exit 2; }
container=well-eater-backup-check
clean() { docker rm -f -v "$container" > /dev/null 2>&1 || true; }
trap clean EXIT
trap 'exit 1' HUP INT TERM
clean

gzip -dc "$1" | tail -n 1 | grep '^-- Dump completed' || { echo "The backup is damaged." >&2; exit 1; }
# In memory and without a network, because it holds data of users.
docker run -d --name "$container" --network none --tmpfs /var/lib/mysql -e MARIADB_DATABASE=well_eater \
  -e MARIADB_USER=check -e MARIADB_PASSWORD=check -e MARIADB_RANDOM_ROOT_PASSWORD=yes mariadb:12.3 > /dev/null
sql() { docker exec -i "$container" mariadb -h127.0.0.1 -ucheck -pcheck well_eater "$@"; }
attempts=60
until sql -e 'select 1' > /dev/null 2>&1; do
  attempts=$((attempts - 1))
  [ "$attempts" -gt 0 ] || { echo "The database did not start." >&2; exit 1; }
  sleep 1
done
gzip -dc "$1" | sql
sql --table -e "
  select (select count(*) from users) accounts, (select count(*) from foods) products,
         (select count(*) from diet_days) days, (select count(*) from meal_foods) positions_in_meals,
         (select max(diet_date) from diet_days) last_day,
         (select version from flyway_schema_history where success order by installed_rank desc limit 1) schema_version"
echo "The backup can be restored."
