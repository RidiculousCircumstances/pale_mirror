#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
base=/home/rd/proj/pale-mirror-work
s=$base/settlement-scaling-20261223
z=$s/f11-recovery-candidate-v2
export z s
i=$base/economic-execution-20261222/code/pale-mirror
u=$base/production-recovery-20261224
j=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
jar=$(echo "$u"/source-d2f02dedb/pale-mirror/pale-mirror-neoforge/build/libs/*.jar); cp="$jar:$(tr ':' '\n' < "$i/build/production-continuity-20261223/repair-bench/classpath"|grep '^/'|paste -sd:):$(find ~/.gradle/caches/modules-2/files-2.1/{com.google.code.gson,org.pcollections} -name '*.jar'|paste -sd:)";
echo "8473c889b85e9b730268e0c3cd15bd2989c81121c2abbd8ed025e2cbb0e89f09  $jar" | sha256sum --check
cd "$(mktemp -d "$s/food-study/jobs.XXXXXX")"
pwd
cp "$here"/*.py .
python3 compare.py >compare.txt
python3 trace.py >trace.txt
python3 look.py >models.txt
python3 single.py
"$j/javac" -d . -cp "$cp" "$here/Probe.java"
LC_ALL=C
"$j/java" -Xmx850m -XX:ActiveProcessorCount=2 -cp ".:$cp" Probe *.json |sed 's/ *$//' >replay.txt
for f in compare.txt trace.txt models.txt replay.txt; do diff -q "$here/$f" "$f"; done
