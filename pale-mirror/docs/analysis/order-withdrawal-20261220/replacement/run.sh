#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
work=/home/rd/proj/pale-mirror-work
J=${JAVA22_HOME:-$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2}/bin
out=$(mktemp -d "$work/replacement-replay.XXXXXXXX")
trap 'rm -rf -- "$out"' EXIT
cp=$(tr ':' '\n' < "$work/production-search-20261220/classpath.txt" | grep -E '(/build/classes/java/(main|testFixtures)$|/src/main/resources$|\.jar$)' | paste -sd: -)
"$J/javac" -proc:none -cp "$cp" -d "$out" Replay.java
"$J/java" -Xmx512m -cp "$out:$cp" io.farfrontier.palemirror.internal.frontier.v3.Replay
