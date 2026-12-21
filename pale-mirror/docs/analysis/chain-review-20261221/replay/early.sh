set -eu
I=$(head -1 /home/rd/proj/pm-governance/pale-mirror/CONTINUITY.md|cut -d' ' -f2)
W=/home/rd/proj/pale-mirror-work;B=$W/production-chain-20261221
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=.:$I/pale-mirror-frontier/build/classes/java/main:$I/pale-mirror-neoforge/build/classes/java/main:$(tr ":" "\n" < "$W/production-search-20261220/classpath.txt"|grep -E "(/build/classes/java/main$|/src/main/resources$|\.jar$)"|paste -sd: -)
F=$(find "$I/pale-mirror-frontier/src/main" -name BatchQuantityProbes.java)
for seq in 9 10 11 12 14 15 20 24 32 12,24,32,48 10,12,24,32,48;do
 d=early$seq;mkdir -p "$d"
 sed -e 's/Math.min(16, maximum)/Math.min(8, maximum)/' -e 's/static List<Long> ascending(long maximum)/static List<Long> roots(long maximum)/' -e "/points.add(maximum);/i\        for (long n : new int[]{$seq,16}) if(n<=maximum) points.add(n);" -e 's/BatchQuantityProbes/RootProbes/g' -e 's/points.addAll(ascending/points.addAll(roots/' "$F" >"$d/RootProbes.java"
 sed 's/BatchQuantityProbes.ascending(upper)/RootProbes.roots(upper)/' "$(dirname "$F")/BatchProductionPlanning.java" >"$d/BatchProductionPlanning.java"
 "$J/javac" -proc:none -cp "$C" -d "$d" "$d"/*.java
 "$J/java" -Xmx800m -cp "$d:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Trial "$1" 1 detail >"$d/$2.log"
 echo "$seq" $(grep CPU "$d/$2.log")
done
