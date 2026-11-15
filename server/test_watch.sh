#!/bin/bash
set -e
BASE=http://127.0.0.1:18901/api/reminder
KEY=01099b31cc604d8593d0010f596daf06
PY=/opt/reminder/venv/bin/python

echo "== health =="
curl -s "$BASE/health"; echo
V=$(curl -s "$BASE/version" | $PY -c 'import sys,json;print(json.load(sys.stdin)["version"])')
echo "initial version=$V"

echo "== create should wake watch quickly =="
( curl -s -m 20 "$BASE/watch?version=$V&timeout=10" > /tmp/reminder-test/watch.out ) &
WPID=$!
sleep 2
TIME=$(date -d '+2 hours' '+%Y-%m-%d %H:%M:%S')
R=$(curl -s -X POST "$BASE/reminders" -H 'Content-Type: application/json' -H "X-Api-Key: $KEY" -d "{\"title\":\"watch-test\",\"time\":\"$TIME\",\"repeat\":\"once\"}")
echo "create=$R"
wait $WPID || true
echo "watch=$(cat /tmp/reminder-test/watch.out)"

ID=$(echo "$R" | $PY -c 'import sys,json;print(json.load(sys.stdin)["data"]["id"])')

echo "== timeout should return changed=false =="
V2=$(curl -s "$BASE/version" | $PY -c 'import sys,json;print(json.load(sys.stdin)["version"])')
START=$(date +%s%N)
curl -s "$BASE/watch?version=$V2&timeout=3"
END=$(date +%s%N)
echo; echo "elapsed_ms=$(( (END-START)/1000000 ))"

echo "== delete should bump version =="
V3=$(curl -s "$BASE/version" | $PY -c 'import sys,json;print(json.load(sys.stdin)["version"])')
( curl -s -m 20 "$BASE/watch?version=$V3&timeout=10" > /tmp/reminder-test/watch2.out ) &
WPID2=$!
sleep 1
curl -s -X DELETE "$BASE/reminders/$ID" -H "X-Api-Key: $KEY" > /dev/null
wait $WPID2 || true
echo "watch2=$(cat /tmp/reminder-test/watch2.out)"

echo "== invalid version =="
curl -s "$BASE/watch?version=abc&timeout=1"; echo