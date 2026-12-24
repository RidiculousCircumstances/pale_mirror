#!/usr/bin/env bash
set -euo pipefail
src=$(cd "$(dirname "$0")" && pwd)
base=/home/rd/proj/pale-mirror-work
i=$base/economic-execution-20261222/code/pale-mirror
u=$base/production-recovery-20261224
s=$base/settlement-scaling-20261223
three=$base/production-continuity-20261223/three/long-candidate
j=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
cd "$(mktemp -d "$s/food-study/recheck.XXXXXX")"
pwd
jar=$(echo "$u"/source-d2f02dedb/pale-mirror/pale-mirror-neoforge/build/libs/*.jar); cp="$jar:$(tr ':' '\n' < "$i/build/production-continuity-20261223/repair-bench/classpath"|grep '^/'|paste -sd:):$(find ~/.gradle/caches/modules-2/files-2.1/{com.google.code.gson,org.pcollections} -name '*.jar'|paste -sd:)";
echo "8473c889b85e9b730268e0c3cd15bd2989c81121c2abbd8ed025e2cbb0e89f09  $jar" | sha256sum --check
python3 "$src/read.py" candidate-v2 player-cold control repeat-control repeat-candidate >counts
"$j/javac" -cp "$cp" -d . "$src/Routes.java"
"$j/java" -Xmx400m -cp ".:$cp" Routes *.tsv >all
{
 python3 "$src/analyse.py"
 python3 "$src/receipts.py" "$s"
 python3 "$src/oven.py" "$three"
} > summary.txt
for file in routes.csv summary.txt; do
 if test -f "$src/$file"; then diff -q "$src/$file" "$file"; fi
done
