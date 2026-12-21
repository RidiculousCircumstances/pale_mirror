set -eu
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=.:$(tr ':' '\n' < ../production-search-20261220/classpath.txt|grep -E '(\.jar$)'|paste -sd: -)
for k in base candidate; do
 taskset -c 4,5 "$J/java" -XX:StartFlightRecording=settings=profile,filename=$k.jfr,dumponexit=true -Xmx750m -cp "$k.jar:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Northwatch frozen.json 9 >profile-$k.log
done
