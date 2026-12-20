#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
W=/home/rd/proj/pale-mirror-work
I=$W/checkpoint-resident-fork-20261114/pale-mirror
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=$I/pale-mirror-frontier/build/classes/java/main:$(cat "$W/production-search-20261220/classpath.txt")
P=io.farfrontier.palemirror.frontier.v3.model.supply
O=$(mktemp -d "$W/idle-check-XXXXXX")
for rev in 435b5dbf6 811831813; do
 d=$O/$rev
 mkdir -p "$d"
 files=(BatchProductionSchedule BatchProductionPlanning BatchPortfolioPlanning ProductionPortfolioChoice ProductionPlanningContinuation ProductionPlanningEvidence)
 if [[ $rev == 811831813 ]];then files+=(BatchQuantityProbes);fi
 for f in "${files[@]}"; do
 git -C "$I" show "$rev:pale-mirror/pale-mirror-frontier/src/main/java/${P//.//}/$f.java" > "$d/$f.java"
 done
 "$J/javac" -proc:none -cp "$C" -d "$d" "$d"/*.java Idle.java
 "$J/java" -Xmx256m -cp "$d:$C" "$P.Idle" > "$d/out"
 if [[ $rev == 811831813 ]]; then
  "$J/javac" -proc:none -cp "$d:$C" -d "$d" Phases.java
  "$J/java" -Xmx256m -cp "$d:$C" "$P.Phases" > "$d/phases"
  diff -u phases.log "$d/phases"
  diff -u candidate.log "$d/out"
 else diff -u baseline.log "$d/out"; fi
done
echo "Verified in $O"
