set -eu
I=$(head -1 /home/rd/proj/pm-governance/pale-mirror/CONTINUITY.md|cut -d' ' -f2)
W=/home/rd/proj/pale-mirror-work;B=$W/production-chain-20261221
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=.:$I/pale-mirror-frontier/build/classes/java/main:$I/pale-mirror-neoforge/build/classes/java/main:$(tr ":" "\n" < "$W/production-search-20261220/classpath.txt"|grep -E "(/build/classes/java/main$|/src/main/resources$|\.jar$)"|paste -sd: -)
F=$(find "$I/pale-mirror-frontier/src/main" -name BatchQuantityProbes.java)
for seq in . 24,32,48,64 32,64 20,24 64,32;do
 "$J/java" -Xmx800m -cp "$seq:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Trial "$1" 1 detail >"$seq/$2.log"
 echo "$seq" $(grep CPU "$seq/$2.log")
done
