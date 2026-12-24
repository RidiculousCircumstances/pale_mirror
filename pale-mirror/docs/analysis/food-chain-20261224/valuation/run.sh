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
cd "$(mktemp -d "$root/../settlement-scaling-20261223/food-study/value-replay.XXXXXX")"
pwd
cp "$here"/{cases.py,Probe.java} .
python3 "$here/wood.py" "$three" >wood.txt
python3 cases.py "$packet/input-1.json"
"$j/javac" -d . -cp "$cp" Probe.java
"$j/java" -XX:ActiveProcessorCount=2 -Xmx850m -cp ".:$cp" Probe base.json closed.json open.json stone.json iron.json both.json local.json close.json faster.json stoneHere.json ironHere.json west.json westOnly.json limit.json grainWest.json fuelWest.json plainWest.json stone1.json stone2.json stone4.json stone8.json noHaul.json >replay.txt
for file in replay.txt wood.txt; do diff -q "$here/$file" "$file"; done
newjar=$(echo "$root"/../production-recovery-20261224/source-d2f02dedb/pale-mirror/pale-mirror-neoforge/build/libs/*.jar)
echo "8473c889b85e9b730268e0c3cd15bd2989c81121c2abbd8ed025e2cbb0e89f09  $newjar" | sha256sum -c -
cp="$newjar:${cp#*:}"
"$j/javac" -d . -cp "$cp" Probe.java
"$j/java" -XX:ActiveProcessorCount=2 -Xmx850m -cp ".:$cp" Probe base.json closed.json open.json stone.json iron.json both.json local.json close.json faster.json stoneHere.json ironHere.json west.json westOnly.json limit.json grainWest.json fuelWest.json plainWest.json stone1.json stone2.json stone4.json stone8.json noHaul.json >new.txt
diff -q replay.txt new.txt
python3 "$here/mining.py" "$three" > mining.txt
diff -q "$here/mining.txt" mining.txt
