#!/usr/bin/env bash
# Oracle og melosys-mock for integrasjonstestene i et IT-shard. CI starter containerne før Maven
# kompilerer, og venter på dem i et eget steg før testene. Testene kobler seg da til
# localhost:1521 og localhost:8083 (USE_LOCAL_DB=true og USE_TEST_CONTAINER=false).
#
# Imagene leses fra it-containere.properties, som testkoden også bruker.
# Bruk: it-containere.sh start|vent

set -u

images="$(dirname "$0")/../../integrasjonstest/src/test/resources/it-containere.properties"
# Som java.util.Properties: valgfrie mellomrom rundt = eller :, og siste forekomst vinner.
image() { tr -d '\r' < "$images" | sed -n "s/^[[:space:]]*$1[[:space:]]*[=:][[:space:]]*//p" | tail -1; }
tid() { date +%H:%M:%S; }
# Containerne som docker run feilet for, så vent kan gi opp med en gang.
feilet="${RUNNER_TEMP:-/tmp}/it-containere.feilet"

start() {
  local oracle_image mock_image
  oracle_image=$(image 'oracle\.image')
  mock_image=$(image 'mock\.image')
  echo "$(tid) Starter $oracle_image og $mock_image"
  rm -f "$feilet"
  if [ -z "$oracle_image" ] || [ -z "$mock_image" ]; then
    echo "::error::Fant ikke oracle.image eller mock.image i $images"
    echo "it-containere.properties" >> "$feilet"
    return 1
  fi
  # Brukeren og databasen er de application-test.yml venter: melosys/melosyspwd på XEPDB1.
  { docker run -d --name oracle -p 1521:1521 \
    -e ORACLE_PASSWORD=melosyspwd -e APP_USER=melosys -e APP_USER_PASSWORD=melosyspwd \
    "$oracle_image" || echo oracle >> "$feilet"; } &
  { docker run -d --name mock -p 8083:8083 \
    -e SPRING_PROFILES_ACTIVE=test -e KAFKA_BOOTSTRAP_SERVERS=placeholder:9092 \
    "$mock_image" || echo mock >> "$feilet"; } &
  wait
}

oracle_klar() {
  [ "$(timeout 10 docker inspect -f '{{.State.Running}}' oracle 2>/dev/null)" = true ] &&
    timeout 10 docker logs oracle 2>&1 | grep 'DATABASE IS READY TO USE' > /dev/null
}
mock_klar() { curl -fs --connect-timeout 2 --max-time 5 -o /dev/null http://localhost:8083/actuator/health; }
har_stoppet() { case "$(timeout 10 docker inspect -f '{{.State.Status}}' "$1" 2>/dev/null)" in exited|dead) true ;; *) false ;; esac; }

vent() {
  local frist=$((SECONDS + 600)) oracle mock
  while true; do
    oracle=nei; mock=nei
    oracle_klar && oracle=ja
    mock_klar && mock=ja
    [ "$oracle" = ja ] && [ "$mock" = ja ] && break
    if [ -s "$feilet" ]; then
      echo "::error::docker run feilet for: $(tr '\n' ' ' < "$feilet" | sed 's/ $//'). Se steget «Container log»."
      exit 1
    fi
    for container in oracle mock; do
      if har_stoppet "$container"; then
        echo "::error::$container-containeren har stoppet. Se steget «Container log»."
        exit 1
      fi
    done
    if [ "$SECONDS" -ge "$frist" ]; then
      echo "::error::Containerne var ikke klare etter 10 min (oracle: $oracle, mock: $mock). Se steget «Container log»."
      exit 1
    fi
    sleep 2
  done
  echo "$(tid) Oracle og mock er klare"
}

case "${1:-}" in
  start) start ;;
  vent) vent ;;
  *) echo "Bruk: it-containere.sh start|vent" >&2; exit 2 ;;
esac
