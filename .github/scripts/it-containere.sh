#!/usr/bin/env bash
# Starter Oracle og melosys-mock for integrasjonstestene i et IT-shard, i bakgrunnen mens Maven
# kompilerer. Testene kobler seg da til localhost:1521 og localhost:8083, som mot docker-compose
# lokalt (USE_LOCAL_DB=true og USE_TEST_CONTAINER=false), i stedet for å starte containerne
# selv etter kompileringen.
#
# Imagene leses fra testkoden, så CI og Testcontainers bruker de samme. Starter ikke
# containerne, skrives årsaken i feilfila, og Maven-steget stopper da i stedet for å vente på databasen.
# Bruk: it-containere.sh <rot i repoet> <feilfil>

set -uo pipefail

rot=${1:?Bruk: it-containere.sh <rot i repoet> <feilfil>}
feilfil=${2:?Bruk: it-containere.sh <rot i repoet> <feilfil>}
tid() { date +%H:%M:%S; }
feil() {
  echo "$(tid) $1"
  # Via mv, så Maven-steget aldri leser en halvskrevet fil.
  echo "$1" > "$feilfil.tmp" && mv "$feilfil.tmp" "$feilfil"
  exit 1
}

itest="$rot/integrasjonstest/src/test/kotlin/no/nav/melosys/itest"
oracle_image=$(sed -n 's/.*"\(ghcr\.io\/[^"]*oracle[^"]*\)".*/\1/p' "$itest/OracleTestContainerBase.kt" | head -1)
mock_image=$(sed -n 's/.*IMAGE_NAME = "\([^"]*\)".*/\1/p' "$itest/mock/MelosysMockContainerConfig.kt" | head -1)
if [ -z "$oracle_image" ] || [ -z "$mock_image" ]; then
  feil "Fant ikke imagene i testkoden (oracle: '$oracle_image', mock: '$mock_image')."
fi

echo "$(tid) Starter $oracle_image og $mock_image"

# Brukeren og databasen er de application-test.yml venter: melosys/melosyspwd på XEPDB1.
docker run -d --name oracle -p 1521:1521 \
  -e ORACLE_PASSWORD=melosyspwd -e APP_USER=melosys -e APP_USER_PASSWORD=melosyspwd \
  "$oracle_image" &
oracle_pid=$!
docker run -d --name mock -p 8083:8083 \
  -e SPRING_PROFILES_ACTIVE=test -e KAFKA_BOOTSTRAP_SERVERS=placeholder:9092 \
  "$mock_image" &
mock_pid=$!
wait "$oracle_pid" || feil "Oracle-containeren startet ikke."
wait "$mock_pid" || feil "Mock-containeren startet ikke."

er_oppe() { [ "$(docker inspect -f '{{.State.Running}}' "$1" 2>/dev/null)" = true ]; }

oracle_klar=false
mock_klar=false
for _ in $(seq 1 300); do
  er_oppe oracle || feil "Oracle-containeren stoppet."
  er_oppe mock || feil "Mock-containeren stoppet."
  # grep uten -q leser hele loggen, så docker logs ikke får SIGPIPE og pipefail gir feil svar.
  # Tidsgrensene på docker logs og curl gjør at et kall som henger, bare gir et nytt forsøk.
  if [ "$oracle_klar" = false ] && timeout 10 docker logs oracle 2>&1 | grep 'DATABASE IS READY TO USE' > /dev/null; then
    oracle_klar=true
    echo "$(tid) Oracle er klar"
  fi
  if [ "$mock_klar" = false ] && curl -fs --connect-timeout 2 --max-time 5 -o /dev/null http://localhost:8083/actuator/health; then
    mock_klar=true
    echo "$(tid) Mock er klar"
  fi
  if [ "$oracle_klar" = true ] && [ "$mock_klar" = true ]; then
    exit 0
  fi
  sleep 2
done

feil "Ikke klar etter 10 min (oracle: $oracle_klar, mock: $mock_klar)."
