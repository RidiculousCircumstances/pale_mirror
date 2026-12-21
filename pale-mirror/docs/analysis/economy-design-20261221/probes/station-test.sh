set -eu
source <(head -6 run.sh)
mkdir -p flip
sed 's/\.thenComparing(SupplyPlanner.Process::id))/\.thenComparing(p -> p.product().equals("minecraft:bread") ? p.id().replace("-bakery-west","-bakery-0west") : p.id()))/' "$(dirname "$F")/BatchProductionSchedule.java" >flip/BatchProductionSchedule.java
"$J/javac" -proc:none -cp "$C" -d flip flip/BatchProductionSchedule.java
for case in a12 b12;do
 for order in normal flip;do
 for extra in . ../chain-review-20261221/early14;do
 out=$order-$case-$(basename "$extra").log
 "$J/java" -Xmx900m -cp "$order:$extra:trial:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Trial ../chain-review-20261221/$case/source/choice-*/input-1.json 1 detail >"$out"
 echo "$out";grep -E 'bread@|CPU ms=' "$out"|cut -c1-140
 done
 done
done
