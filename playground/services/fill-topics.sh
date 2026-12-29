#!/bin/sh
# Makes a topic of each file of topics/, unless it's already there, with a record for each line.
set -e
cd /opt/kafka/bin
broker=localhost:9092
tries=0
until there=$(./kafka-topics.sh --bootstrap-server $broker --list 2>/dev/null); do
  tries=$((tries + 1)); [ $tries -lt 30 ] || { echo "the broker doesn't answer" >&2; exit 1; }
  sleep 1
done
for file in /services/topics/*.jsonl; do
  topic=$(basename "$file" .jsonl)
  echo "$there" | grep -qx "$topic" && continue
  # A single partition keeps the records in order, and they stay there for good
  ./kafka-topics.sh --bootstrap-server $broker --create --topic "$topic" --partitions 1 --config retention.ms=-1
  ./kafka-console-producer.sh --bootstrap-server $broker --topic "$topic" < "$file"
done
