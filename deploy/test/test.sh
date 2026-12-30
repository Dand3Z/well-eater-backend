#!/bin/sh
# Tries deploy/server.sh with good and broken versions on a disposable server in Docker. Needs a built JAR.
set -eu
cd "$(dirname "$0")/../.."
frontend=${FRONTEND_DIR:-../well-eater-frontend}
jar=$(ls target/*.jar)
server=well-eater-deploy-test
db=$server-db

clean() {
  docker rm -f -v "$server" "$db" > /dev/null 2>&1 || true
  docker network rm "$server" > /dev/null 2>&1 || true
}
trap clean EXIT
trap 'exit 1' HUP INT TERM
clean

on_server() { docker exec -i -e START_SECONDS=25 "$server" sh -c "$1"; }
sql() { docker exec "$db" mariadb -N -B -h127.0.0.1 -utest -ptest-password well_eater -e "$1"; }
step() { echo "--- $1"; }
expect() {
  if [ "$2" != "$3" ]; then
    echo "FAILED: $1: expected \"$3\", got \"$2\"" >&2
    exit 1
  fi
}
version() { on_server "basename \$(readlink /srv/well-eater/$1) 2> /dev/null || echo none"; }
page() { on_server 'curl -s http://127.0.0.1:3360/'; }
health() { on_server 'curl -s "http://[::1]:8080/actuator/health"' || true; }
# upload VERSION [shell command changing the upload]
upload() {
  on_server "rm -rf /root/up && mkdir -p /root/up/release/frontend && cd /root/up && cp /root/server.sh . &&
    cp /root/app.jar release/well-eater.jar && cp /root/migrations.txt release/ && echo 'page $1' > release/frontend/index.html && ${2:-true}"
}
# run EXPECTED_EXIT ACTION [ARGUMENT]; the output is in $output
run() {
  code=0
  output=$(on_server "cd /root/up && echo RESTORE | sh server.sh $2 ${3:-}" 2>&1) || code=$?
  [ "$code" = "$1" ] || { echo "$output"; expect "exit code of $2" "$code" "$1"; }
}

step "Starting the server and the database"
docker build -q -t "$server" deploy/test > /dev/null
docker network create "$server" > /dev/null
docker run -d --name "$db" --network "$server" -e MARIADB_DATABASE=well_eater -e MARIADB_USER=test \
  -e MARIADB_PASSWORD=test-password -e MARIADB_RANDOM_ROOT_PASSWORD=yes mariadb:12.3 > /dev/null
docker run -d --name "$server" --network "$server" --privileged --tmpfs /run --tmpfs /tmp ${SSH_PORT:+-p "127.0.0.1:$SSH_PORT:22"} "$server" > /dev/null
until sql 'select 1' > /dev/null 2>&1; do sleep 1; done
on_server 'echo 0 > /proc/sys/net/ipv6/conf/lo/disable_ipv6'
docker cp -q "$jar" "$server:/root/app.jar"
docker cp -q deploy/server.sh "$server:/root/server.sh"
for unit in welleater.service welleater-backup.service welleater-backup.timer; do
  docker cp -q "deploy/systemd/$unit" "$server:/etc/systemd/system/"
done
docker cp -q deploy/systemd/welleater.service.d "$server:/etc/systemd/system/"
docker cp -q "$frontend/deploy/nginx/well-eater.conf" "$server:/etc/nginx/sites-enabled/well-eater"
ls src/main/resources/db/migration | on_server 'cat > /root/migrations.txt'
private=$(openssl ecparam -name prime256v1 -genkey -noout | openssl pkcs8 -topk8 -nocrypt -outform DER | base64 | tr -d '\n')
public=$(echo "$private" | base64 -d | openssl pkey -inform DER -pubout -outform DER | base64 | tr -d '\n')
on_server 'umask 077; cat > /etc/default/welleater.env' <<ENV
SPRING_PROFILES_ACTIVE=prod
SERVER_ADDRESS=::1
WELL_EATER_DATABASE_HOST=$db
WELL_EATER_DATABASE_PORT=3306
WELL_EATER_DATABASE=well_eater
WELL_EATER_DATABASE_USER=test
WELL_EATER_DATABASE_PASSWORD="test-password"
WELL_EATER_CORS_ALLOWED_ORIGINS=https://welleater.tojest.dev
WELL_EATER_CLIENT_IP_HEADER=X-Real-IP
WELL_EATER_JWT_PRIVATE_KEY=$private
WELL_EATER_JWT_PUBLIC_KEY=$public
ENV
on_server 'systemctl daemon-reload; systemctl restart nginx'
[ -z "${PREPARE_ONLY:-}" ] || { trap - EXIT; echo "The server is ready"; exit 0; }

one=20260101-000001-aaaaaaa-bbbbbbb
two=20260101-000002-aaaaaaa-bbbbbbb
three=20260101-000003-aaaaaaa-bbbbbbb
four=20260101-000004-aaaaaaa-bbbbbbb
five=20260101-000005-aaaaaaa-bbbbbbb

step "The first version"
upload one
run 0 deploy "$one"
expect page "$(page)" "page one"
expect health "$(health)" '{"status":"UP"}'

step "The second version and back"
upload two
run 0 deploy "$two"
expect page "$(page)" "page two"
expect previous "$(version previous)" "$one"
run 0 rollback
expect page "$(page)" "page one"
run 1 rollback
expect "current after a refused rollback" "$(version current)" "$one"

step "A version that does not start"
upload three 'echo broken > release/well-eater.jar'
run 1 deploy "$three"
expect current "$(version current)" "$one"
expect page "$(page)" "page one"
expect health "$(health)" '{"status":"UP"}'
expect "removed version" "$(on_server "ls /srv/well-eater/releases | grep -c $three || true")" 0

step "A database that cannot be saved"
upload three
on_server 'mv /usr/bin/mariadb-dump /usr/bin/mariadb-dump.real; printf "#!/bin/sh\necho cut off\n" > /usr/bin/mariadb-dump; chmod +x /usr/bin/mariadb-dump'
run 1 deploy "$three"
on_server 'mv /usr/bin/mariadb-dump.real /usr/bin/mariadb-dump; sleep 15'
expect current "$(version current)" "$one"
expect health "$(health)" '{"status":"UP"}'

step "A version that changes the database and fails"
sql "insert into macronutrients (id, kcal, proteins, fats, carbs) values (7, 1, 1, 1, 1)"
upload four 'mkdir -p BOOT-INF/classes/db/migration &&
  echo "CREATE TABLE added_later (id INT); DELETE FROM macronutrients WHERE id = 7;" > BOOT-INF/classes/db/migration/V98__Good.sql &&
  echo "THIS IS NOT SQL;" > BOOT-INF/classes/db/migration/V99__Bad.sql &&
  zip -q release/well-eater.jar BOOT-INF/classes/db/migration/*.sql && printf "V98__Good.sql\nV99__Bad.sql\n" >> release/migrations.txt'
run 1 deploy "$four"
expect service "$(on_server 'systemctl is-active welleater || true')" inactive
expect "deleted row" "$(sql 'select count(*) from macronutrients where id = 7')" 0
run 1 rollback
run 0 restore
expect current "$(version current)" "$one"
expect health "$(health)" '{"status":"UP"}'
expect "restored row" "$(sql 'select count(*) from macronutrients where id = 7')" 1
expect "added table" "$(sql "show tables like 'added_later'")" ""

step "The next good version"
upload five
run 0 deploy "$five"
expect page "$(page)" "page five"
expect "private backups" "$(on_server 'stat -c %a /srv/well-eater/backups /srv/well-eater/backups/*.gz | sort -u | tr "\n" " "')" "600 700 "
expect "kept backups" "$(on_server 'ls /srv/well-eater/backups | wc -l')" 5

step "The monthly backup"
on_server 'for month in 01 02 03 04 05 06 07 08 09 10 11 12; do touch -d 2025-01-01 /srv/well-eater/monthly/2025$month"01-033000-monthly.sql.gz"; done'
run 0 status
expect "warning about old backups" "$(echo "$output" | grep -c WARNING)" 1
on_server 'systemctl enable -q --now welleater-backup.timer && systemctl start welleater-backup.service'
expect "kept monthly backups" "$(on_server 'ls /srv/well-eater/monthly | wc -l')" 12
expect "removed the oldest" "$(on_server 'ls /srv/well-eater/monthly | head -n 1')" 20250201-033000-monthly.sql.gz
expect timer "$(on_server 'systemctl is-active welleater-backup.timer')" active
run 0 status
expect "warning about old backups" "$(echo "$output" | grep -c WARNING)" 0
monthly=$(on_server 'ls /srv/well-eater/monthly | tail -n 1')
sql "delete from macronutrients where id = 7; create table added_later (id int)"
run 1 load no-such-backup.sql.gz
run 0 load "$monthly"
expect "loaded row" "$(sql 'select count(*) from macronutrients where id = 7')" 1
expect "added table" "$(sql "show tables like 'added_later'")" ""
expect current "$(version current)" "$five"
expect health "$(health)" '{"status":"UP"}'
on_server 'mv /usr/bin/mariadb-dump /usr/bin/mariadb-dump.real; printf "#!/bin/sh\necho cut off\n" > /usr/bin/mariadb-dump; chmod +x /usr/bin/mariadb-dump'
expect "failed backup" "$(on_server 'systemctl start welleater-backup.service 2> /dev/null || echo failed')" failed
expect "monthly backups after a failure" "$(on_server 'ls /srv/well-eater/monthly | wc -l; gzip -t /srv/well-eater/monthly/'"$monthly"' && echo good')" "12
good"
on_server 'mv /usr/bin/mariadb-dump.real /usr/bin/mariadb-dump'
run 0 status
echo "$output"
echo "All steps passed"
