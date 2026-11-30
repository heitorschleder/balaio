#!/usr/bin/env bash
# Checks that the compose Kafka broker keeps its data across `docker compose down` + `up`.
#
# It starts only the kafka service under a throwaway project name, writes one record, recreates the
# container (volumes kept, as a normal `down` does), and expects the record to still be there.
# Without KAFKA_LOG_DIRS pointing at the mounted volume, the broker writes to /tmp/kafka-logs inside
# the container layer and the record is gone after the recreate.
#
# Usage: scripts/check-kafka-durability.sh   (needs Docker; takes about a minute)
set -euo pipefail

cd "$(dirname "$0")/.."
project="balaio-kafka-durability-$$"
topic="durability.check"
compose=(docker compose -p "$project" -f compose.yaml)
kafka_bin=/opt/kafka/bin

cleanup() { "${compose[@]}" down -v --remove-orphans >/dev/null 2>&1 || true; }
trap cleanup EXIT

end_offset() {
  "${compose[@]}" exec -T kafka "$kafka_bin/kafka-get-offsets.sh" \
    --bootstrap-server localhost:9092 --topic "$topic" 2>/dev/null | awk -F: '{print $3}' || true
}

echo "Starting kafka (project $project)..."
"${compose[@]}" up -d --wait kafka >/dev/null 2>&1

"${compose[@]}" exec -T kafka "$kafka_bin/kafka-topics.sh" --bootstrap-server localhost:9092 \
  --create --topic "$topic" --partitions 1 --replication-factor 1 >/dev/null
echo "one record" | "${compose[@]}" exec -T kafka "$kafka_bin/kafka-console-producer.sh" \
  --bootstrap-server localhost:9092 --topic "$topic" >/dev/null

before="$(end_offset)"
echo "End offset before recreate: ${before:-none}"

echo "Recreating the container (down, then up; volumes kept)..."
"${compose[@]}" down >/dev/null 2>&1
"${compose[@]}" up -d --wait kafka >/dev/null 2>&1

after="$(end_offset)"
echo "End offset after recreate: ${after:-none}"

if [[ "$before" == "1" && "$after" == "1" ]]; then
  echo "OK: the record survived the recreate."
else
  echo "FAIL: expected end offset 1 before and after, got '${before:-none}' and '${after:-none}'." >&2
  exit 1
fi
