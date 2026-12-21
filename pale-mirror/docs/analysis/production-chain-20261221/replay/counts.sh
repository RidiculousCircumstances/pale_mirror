set -eu
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=$(tr ':' '\n' < ../production-search-20261220/classpath.txt |grep -E '(\.jar$)'|paste -sd: -)
S=pale-mirror/pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/supply/BatchProductionSchedule.java
sed -e 's/class Geo/class Count/' -e '/var bean=/i\   BatchProductionSchedule.copies=0; BatchProductionSchedule.variants=0;' -e '/if(run==0)/c\   System.out.println(c.progress()+" copies="+BatchProductionSchedule.copies+" variants="+BatchProductionSchedule.variants);' Geo.java >Count.java
for k in base candidate final renewal;do
 ref=4b2b16f14; inputs=frozen
 if [ "$k" = candidate ];then ref=fdc9de8c0;inputs="frozen geo zero";fi
 if [ "$k" = final ];then ref=6db77d658;inputs="frozen geo zero";fi
 if [ "$k" = renewal ];then ref=c2d54ce96;inputs="frozen geo zero";fi
 mkdir -p "$k-counts"
 git -C "$1" show "$ref:$S" |sed -e '/    BatchProductionSchedule(BatchProductionSchedule s) {/i\    static long copies,variants;' -e '/    BatchProductionSchedule(BatchProductionSchedule s) {/a\        copies++;' -e '/^        basis = b;/a\        variants++;' >"$k-counts/BatchProductionSchedule.java"
 "$J/javac" -proc:none -cp "$k.jar:$C" -d "$k-counts" "$k-counts/BatchProductionSchedule.java" Count.java
 for input in $inputs;do
 "$J/java" -Xmx750m -cp "$k-counts:$k.jar:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Count "$input.json" 1 >"$k-$input-counts.log"
 done
done
