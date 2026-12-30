#!/bin/sh
# Builds both applications and installs them on the server over SSH, or goes back to the previous version.
# Usage and the first installation: deploy/README.md.
set -eu

usage() {
  cat >&2 <<'TEXT'
Usage: sh deploy/deploy.sh SERVER [deploy|rollback|restore|status|backup|load NAME]

SERVER is a name from ~/.ssh/config or ssh://user@host:port.
  deploy    build, install and start a new version (default)
  rollback  start the previous version again; the database must not have changed between them
  restore   like rollback, but also brings back the database from before the current version
  status    show installed versions and backups
  backup    save the database now and download it to this computer
  load      bring back the database from the backup NAME, shown by status

FRONTEND_DIR  frontend repository, when it is not next to this one
SSH_OPTIONS   additional options of ssh, e.g. "-i key"
BACKUP_DIR    directory for downloaded backups, ~/well-eater-backups by default
TEXT
  exit 2
}

fail() {
  echo "$1" >&2
  exit 1
}

[ $# -ge 1 ] || usage
server=$1
action=${2:-deploy}
case $server in -*) usage ;; esac
argument=
case $action in
  deploy | rollback | restore | status | backup) [ $# -le 2 ] || usage ;;
  load)
    [ $# -eq 3 ] || usage
    argument=$3
    # It becomes a part of a command on the server.
    case $argument in *[!A-Za-z0-9.-]* | .* | -* | '') usage ;; esac
    ;;
  *) usage ;;
esac

backend=$(cd "$(dirname "$0")/.." && pwd)
frontend=${FRONTEND_DIR:-$backend/../well-eater-frontend}
work=$(mktemp -d /tmp/well-eater.XXXXXX)

# One connection for all commands, so a password is needed only once.
remote() {
  # shellcheck disable=SC2086 # the options are separate words
  ssh ${SSH_OPTIONS:-} -o ControlMaster=auto -o ControlPersist=60 -o "ControlPath=$work/ssh" "$@"
}
finish() {
  remote -O exit "$server" 2>/dev/null || true
  rm -rf "/tmp/${work##/tmp/}"
}
trap finish EXIT
trap 'exit 1' HUP INT TERM

# A version must be possible to find in Git later. Finder rewrites .DS_Store all the time.
commit_of() {
  [ -z "$(git -C "$1" status --porcelain -- . ':(exclude)*.DS_Store')" ] || fail "Commit or discard the changes in $1 first."
  git -C "$1" rev-parse --short=7 HEAD
}

mkdir "$work/upload"
cp "$backend/deploy/server.sh" "$work/upload/"
if [ "$action" = deploy ]; then
  [ -f "$frontend/package.json" ] || fail "Frontend not found in $frontend. Set FRONTEND_DIR."
  # The privacy policy must say who is responsible for the data.
  grep -qs '^VITE_WELL_EATER_ADMINISTRATOR=.' "$frontend/.env.production.local" ||
    fail "Set VITE_WELL_EATER_ADMINISTRATOR (name and contact) in $frontend/.env.production.local."
  backend_commit=$(commit_of "$backend")
  frontend_commit=$(commit_of "$frontend")
  version=$(date -u +%Y%m%d-%H%M%S)-$backend_commit-$frontend_commit
  argument=$version

  echo "Building $version"
  (cd "$backend" && sh ./mvnw -B -ntp -q clean verify)
  (cd "$frontend" && npm ci --no-audit --no-fund && npm test && npm run build)

  release=$work/upload/release
  mkdir "$release"
  set -- "$backend"/target/*.jar
  [ $# -eq 1 ] || fail "Expected one JAR in $backend/target."
  cp "$1" "$release/well-eater.jar"
  cp -R "$frontend/dist" "$release/frontend"
  (cd "$backend/src/main/resources/db/migration" && ls) > "$release/migrations.txt"
fi

echo "Connecting to $server"
COPYFILE_DISABLE=1 tar --no-xattrs -C "$work/upload" -czf - . |
  remote "$server" 'rm -rf ~/well-eater-upload && mkdir -m 700 ~/well-eater-upload && tar -C ~/well-eater-upload -xzf -'
# The user who may download the copy.
[ "$action" != backup ] || argument='$(id -u)'
# A terminal, because sudo, "restore" and "load" ask questions.
remote -t "$server" "cd ~/well-eater-upload && if [ \"\$(id -u)\" = 0 ]; then sh server.sh $action $argument; else sudo sh server.sh $action $argument; fi"

if [ "$action" = backup ]; then
  umask 077
  directory=${BACKUP_DIR:-$HOME/well-eater-backups}
  mkdir -p "$directory"
  file=$directory/$(date -u +%Y%m%d-%H%M%S)-monthly.sql.gz
  remote "$server" 'cat ~/well-eater-upload/download.sql.gz && rm -f ~/well-eater-upload/download.sql.gz' > "$file"
  gzip -dc "$file" | tail -n 1 | grep -q '^-- Dump completed' || fail "$file is damaged. Try again."
  echo "Downloaded $file"
fi
