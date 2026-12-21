set -eu
I=$(head -1 /home/rd/proj/pm-governance/pale-mirror/CONTINUITY.md|cut -d' ' -f2)
W=/home/rd/proj/pale-mirror-work;B=$W/production-chain-20261221
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=.:$I/pale-mirror-frontier/build/classes/java/main:$I/pale-mirror-neoforge/build/classes/java/main:$(tr ":" "\n" < "$W/production-search-20261220/classpath.txt"|grep -E "(/build/classes/java/main$|/src/main/resources$|\.jar$)"|paste -sd: -)
F=$(find "$I/pale-mirror-frontier/src/main" -name BatchQuantityProbes.java)
for seq in 24,32,48,64 32,64 20,24 48,64 64,32 4,8,16,32 12,24,48;do
 mkdir -p "$seq"
 sed "/points.add(maximum);/i\        for (long n : new int[]{$seq}) if(n<=maximum) points.add(n);" "$F" >"$seq/BatchQuantityProbes.java"
 "$J/javac" -proc:none -cp "$C" -d "$seq" "$seq/BatchQuantityProbes.java"
 "$J/java" -Xmx800m -cp "$seq:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Trial "$B/geo.json" 1 detail >"$seq/trial.log"
 echo "$seq" $(grep CPU "$seq/trial.log")
done
