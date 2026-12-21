#!/usr/bin/env bash
set -euo pipefail
base=$(cd "$(dirname "$0")" && pwd)
root=${1:?pass the Pale Mirror implementation directory with compiled Frontier classes}
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1
cp="$root/pale-mirror-frontier/build/classes/java/main"
for library in org.jgrapht/jgrapht-core/1.5.3 org.jheaps/jheaps/0.14 org.pcollections/pcollections/5.0.0; do
    version=${library##*/}
    artifact=${library%/*}
    jar=$(find "$cache/$library" -name "${artifact##*/}-$version.jar" -print -quit)
    test -f "$jar"
    cp="$cp:$jar"
done
mkdir -p "$root/build"
out=$(mktemp -d "$root/build/chain-probe.XXXXXXXX")
trap 'rm -rf -- "$out"' EXIT
javac -proc:none -cp "$cp" -d "$out" "$base/ChainProbe.java"
java -cp "$out:$cp" io.farfrontier.palemirror.frontier.v3.model.supply.ChainProbe > "$out/result"
diff -u "$base/expected.txt" "$out/result"
if [[ $# -ge 2 ]]; then
    python3 "$base/night.py" "$2" > "$out/night"
    diff -u "$base/night.txt" "$out/night"
fi
