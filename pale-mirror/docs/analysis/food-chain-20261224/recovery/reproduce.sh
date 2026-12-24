#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=/home/rd/proj/pale-mirror-work/production-continuity-20261223
three=$root/three/long-candidate
packet=$three/clearwater-late-choice-retry/source/choice-b792529a-f85c-4dba-9cfe-7b0df6324dda
jar=$root/artifacts/pale_mirror-50fe9a7b2.jar
echo "bbb35e3e5709faed5eaf47f0b30814ed93f0a08737f2c3221dcf27f88e0a21ab  $jar" | sha256sum -c -
j=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
deps=$root/../economic-execution-20261222/code/pale-mirror/build/production-continuity-20261223/repair-bench/classpath
cp="$jar:$(tr ':' '\n' < "$deps"|grep '^/'|paste -sd:):$(find ~/.gradle/caches/modules-2/files-2.1/{com.google.code.gson,org.pcollections} -name '*.jar'|paste -sd:)"
scratch=$(mktemp -d "$root/../settlement-scaling-20261223/food-study/replay.XXXXXX")
cd "$scratch"
echo "$scratch"
run(){ "$j/java" -Xmx850m -XX:ActiveProcessorCount=2 -cp ".:$cp" "$@"; }
run io.farfrontier.palemirror.internal.frontier.v3.trace.ProductionChoiceReplay "$packet"
python3 "$here/check.py" "$packet" >check.txt
python3 "$here/hearth.py" "$three" >hearth.txt
python3 "$here/forge.py" "$packet/input-1.json"
"$j/javac" -d . -cp "$cp" "$here/Probe.java"
run Probe "$packet/input-1.json" forge{0,148,149,298,12000,96000}.json >forge.txt
for f in check.txt hearth.txt forge.txt; do diff -u "$here/$f" "$f"; done
