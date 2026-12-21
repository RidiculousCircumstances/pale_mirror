set -eu
I=$(head -1 /home/rd/proj/pm-governance/pale-mirror/CONTINUITY.md|cut -d' ' -f2)
W=/home/rd/proj/pale-mirror-work;B=$W/production-chain-20261221
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=.:$I/pale-mirror-frontier/build/classes/java/main:$I/pale-mirror-neoforge/build/classes/java/main:$(tr ":" "\n" < "$W/production-search-20261220/classpath.txt"|grep -E "(/build/classes/java/main$|/src/main/resources$|\.jar$)"|paste -sd: -)
F=$(find "$I/pale-mirror-frontier/src/main" -name BatchQuantityProbes.java)
"$J/javac" -proc:none -cp "$C" -d . Repeat.java
for input in ../chain-review-20261221/{a,b}12/source/choice-*/input-1.json "$B/frozen.json";do
 echo "$input"
 "$J/java" -Xmx900m -cp "$C" io.farfrontier.palemirror.frontier.v3.model.supply.Repeat "$input"
done
