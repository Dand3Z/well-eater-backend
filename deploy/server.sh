#!/bin/sh
# Runs on the server as root; sent and started by deploy.sh, and once a month by welleater-backup.timer.
#
# /srv/well-eater/releases/VERSION/  well-eater.jar, frontend/, migrations.txt
# /srv/well-eater/current            link to the running version; used by nginx and systemd
# /srv/well-eater/previous           link to the version before it
# /srv/well-eater/backups/           the database from before each version
# /srv/well-eater/monthly/           regular copies of the database
# /srv/well-eater/server.sh          this file, for the timer
set -eu

ROOT=/srv/well-eater
ENV_FILE=/etc/default/welleater.env
SERVICE=welleater
PAGE=http://127.0.0.1:3360/
KEPT_RELEASES=3
KEPT_BACKUPS=5
KEPT_MONTHLY=12
START_SECONDS=${START_SECONDS:-120}

fail() {
  echo "ERROR: $1" >&2
  exit 1
}

# --- database ---------------------------------------------------------------------------------

setting() {
  sed -n "s/^$1=//p" "$ENV_FILE" | tail -n 1 | tr -d '\r' | sed "s/^\(['\"]\)\(.*\)\1\$/\2/"
}

# Newer packages have only the mariadb names, older ones only the mysql names.
tool() {
  command -v "$1" || command -v "$2"
}

# The password goes through the environment, because other users can see arguments of processes.
with_database() {
  program=$1
  shift
  MYSQL_PWD=$(setting WELL_EATER_DATABASE_PASSWORD) "$program" -h "$(setting WELL_EATER_DATABASE_HOST)" \
    -P "$(setting WELL_EATER_DATABASE_PORT)" -u "$(setting WELL_EATER_DATABASE_USER)" "$@"
}

query() {
  with_database "$client" -N -B "$database" -e "$1"
}

# Changes also after a migration that failed halfway.
schema_state() {
  query 'select count(*), sum(success) from flyway_schema_history' 2>/dev/null || echo unknown
}

# back_up DIRECTORY/NAME
back_up() {
  echo "Saving the database"
  file=$ROOT/$1.sql
  (umask 077 && with_database "$dump" --single-transaction --no-tablespaces "$database" > "$file") || return 1
  # A dump that was cut off has no such line.
  tail -n 1 "$file" | grep -q '^-- Dump completed' || return 1
  gzip -f "$file"
}

# --- versions ---------------------------------------------------------------------------------

# An empty name stops the script instead of removing the whole directory.
remove_release() {
  rm -rf "/srv/well-eater/releases/${1:?}"
}

# remove_backup DIRECTORY NAME
remove_backup() {
  rm -f "/srv/well-eater/${1:?}/${2:?}"
}

version_of() {
  if [ -L "$ROOT/$1" ]; then basename "$(readlink "$ROOT/$1")"; fi
}

# Replaces the link in one step, so nginx never sees it missing.
point() {
  if [ -n "$2" ]; then
    ln -sfn "releases/$2" "$ROOT/.$1"
    mv -T "$ROOT/.$1" "$ROOT/$1"
  elif [ -L "$ROOT/$1" ]; then
    unlink "$ROOT/$1"
  fi
}

start_and_check() {
  systemctl start "$SERVICE" || return 1
  port=$(setting WELL_EATER_BACKEND_APP_PORT)
  waited=0
  while [ "$waited" -lt "$START_SECONDS" ]; do
    if curl -fs -m 15 -o /dev/null "http://[::1]:${port:-8080}/actuator/health"; then
      return 0
    fi
    sleep 2
    waited=$((waited + 2))
  done
  return 1
}

check_page() {
  if curl -fs -m 10 "$PAGE" | cmp -s - "$ROOT/current/frontend/index.html"; then
    echo "nginx serves the page of this version"
  else
    echo "WARNING: nginx does not serve $ROOT/current/frontend at $PAGE. Check its configuration." >&2
  fi
}

# Only names given by deploy.sh; newest first.
listed() {
  ls -1r "$ROOT/$1" | grep -E '^[0-9]{8}-[0-9]{6}-' || true
}

remove_old() {
  listed releases | tail -n +$((KEPT_RELEASES + 1)) | while read -r old_release; do
    if [ "$old_release" != "$(version_of current)" ] && [ "$old_release" != "$(version_of previous)" ]; then
      remove_release "$old_release"
    fi
  done
  keep_backups backups "$KEPT_BACKUPS"
}

keep_backups() {
  listed "$1" | tail -n +$(($2 + 1)) | while read -r old_backup; do remove_backup "$1" "$old_backup"; done
}

# Never leave the page switched off after an unexpected error or a lost connection.
stopped=no
stop_service() {
  stopped=yes
  systemctl stop "$SERVICE"
}
trap 'if [ "$stopped" = yes ]; then systemctl start "$SERVICE"; fi' EXIT
trap 'exit 1' HUP INT TERM

# --- actions ----------------------------------------------------------------------------------

deploy() {
  version=$1
  old=$(version_of current)
  older=$(version_of previous)
  for file in well-eater.jar migrations.txt frontend/index.html; do
    [ -f "release/$file" ] || fail "The upload has no $file."
  done
  mv release "$ROOT/releases/$version"
  chown -R root:root "$ROOT/releases/$version"
  chmod -R u=rwX,go=rX "$ROOT/releases/$version"
  install -m 755 server.sh "$ROOT/.server.sh"
  mv "$ROOT/.server.sh" "$ROOT/server.sh"

  stop_service
  if ! back_up "backups/$version"; then
    remove_release "$version"
    remove_backup backups "$version.sql"
    fail "The database could not be saved. The old version is starting again."
  fi
  before=$(schema_state)
  point previous "$old"
  point current "$version"
  echo "Starting $version"
  if start_and_check; then
    stopped=no
    check_page
    remove_old
    echo "Installed $version"
    return
  fi

  journalctl -u "$SERVICE" -n 40 --no-pager >&2 || true
  systemctl stop "$SERVICE"
  if [ "$before" != "$(schema_state)" ]; then
    stopped=no
    fail "$version does not work and has already changed the database. The page is stopped.
Fix it and deploy again, or go back with \"restore\"."
  fi
  if [ -z "$old" ]; then
    stopped=no
    fail "$version does not work and there is no previous version. The database has not changed. The service is stopped."
  fi
  echo "Going back to $old" >&2
  point current "$old"
  point previous "$older"
  remove_release "$version"
  start_and_check || fail "$old does not work either. See: journalctl -u $SERVICE"
  stopped=no
  fail "$version does not work; $old is running again. The reason is in the log above."
}

require_previous() {
  current=$(version_of current)
  previous=$(version_of previous)
  [ -n "$previous" ] || fail "There is no previous version."
}

switch_to_previous() {
  point current "$previous"
  point previous ""
  echo "Starting $previous"
  start_and_check || fail "$previous does not work. See: journalctl -u $SERVICE"
  stopped=no
  check_page
  echo "Running $previous"
}

rollback() {
  require_previous
  cmp -s "$ROOT/current/migrations.txt" "$ROOT/previous/migrations.txt" ||
    fail "$current changed the database, so $previous would not work. Use \"restore\"; it removes data saved since then."
  stop_service
  switch_to_previous
}

# load_database FILE EXPLANATION; asks, stops the service and leaves it stopped
load_database() {
  backup=$1
  [ -f "$backup" ] || fail "There is no $backup."
  gzip -t "$backup" || fail "$backup is damaged."
  # Tables added later are not in the backup and would block the same migration next time.
  added=$(query 'show tables' | while read -r table; do
    gzip -dc "$backup" | grep -F "CREATE TABLE \`$table\`" > /dev/null || echo "$table"
  done)

  echo "$2"
  echo "EVERYTHING users saved since then will be lost: $(date -r "$backup")."
  for table in $added; do echo "The table $table will be removed."; done
  printf 'Type RESTORE to continue: '
  read -r answer
  [ "$answer" = RESTORE ] || fail "Nothing was changed."

  stop_service
  back_up "backups/$(date -u +%Y%m%d-%H%M%S)-before-restore" || fail "The present database could not be saved. Nothing was changed."
  {
    echo 'SET FOREIGN_KEY_CHECKS=0;'
    for table in $added; do echo "DROP TABLE \`$table\`;"; done
    gzip -dc "$backup"
  } | with_database "$client" "$database" || {
    stopped=no
    fail "Restoring failed; the service is stopped. The database from a moment ago is in $ROOT/backups."
  }
}

restore() {
  require_previous
  load_database "$ROOT/backups/$current.sql.gz" "This brings back the database from before $current and starts $previous."
  switch_to_previous
}

# load NAME; the running version stays and updates an older database by itself
load() {
  current=$(version_of current)
  for directory in monthly backups; do
    if [ -f "$ROOT/$directory/$1" ]; then
      load_database "$ROOT/$directory/$1" "This brings back the database $1 and starts $current."
      start_and_check || fail "$current does not work with this database. See: journalctl -u $SERVICE"
      stopped=no
      echo "Running $current"
      return
    fi
  done
  fail "There is no backup $1. See \"status\"."
}

# backup [USER]; with a user also leaves a copy to download in the present directory
backup() {
  name=monthly/$(date -u +%Y%m%d-%H%M%S)-monthly
  if ! back_up "$name"; then
    remove_backup monthly "$(basename "$name").sql"
    fail "The database could not be saved."
  fi
  keep_backups monthly "$KEPT_MONTHLY"
  if [ -n "${1:-}" ]; then
    install -m 600 -o "$1" "$ROOT/$name.sql.gz" download.sql.gz
  fi
  echo "Saved $name.sql.gz"
}

status() {
  echo "Current:  $(version_of current)"
  echo "Previous: $(version_of previous)"
  echo "Service:  $(systemctl is-active "$SERVICE" || true)"
  echo "Backups made before new versions:"
  listed backups
  echo "Regular backups:"
  listed monthly
  if [ -z "$(find "$ROOT/monthly" -name '*.sql.gz' -mtime -35)" ]; then
    echo "WARNING: no regular backup in the last 35 days. See: systemctl status welleater-backup.timer welleater-backup" >&2
  fi
}

# --- start ------------------------------------------------------------------------------------

[ "$(id -u)" = 0 ] || fail "Run as root."
[ -f "$ENV_FILE" ] || fail "There is no $ENV_FILE."
client=$(tool mariadb mysql) && dump=$(tool mariadb-dump mysqldump) || fail "Install the MariaDB client (mariadb-client)."
command -v curl > /dev/null || fail "Install curl."
database=$(setting WELL_EATER_DATABASE)
[ -n "$database" ] || fail "WELL_EATER_DATABASE is missing in $ENV_FILE."
mkdir -p "$ROOT/releases"
mkdir -p -m 700 "$ROOT/backups" "$ROOT/monthly"
exec 9> "$ROOT/.lock"
flock -w "$([ "${1:-}" = backup ] && echo 600 || echo 0)" 9 || fail "Another deployment is running."

case ${1:-} in
  deploy) deploy "$2" ;;
  rollback) rollback ;;
  restore) restore ;;
  backup) backup "${2:-}" ;;
  load) load "$2" ;;
  status) status ;;
  *) fail "Unknown action." ;;
esac
