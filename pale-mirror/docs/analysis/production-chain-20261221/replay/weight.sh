set -eu
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=.:$(tr ':' '\n' < ../production-search-20261220/classpath.txt|grep -E '(\.jar$)'|paste -sd: -)
"$J/javac" -proc:none -cp "candidate.jar:$C" -d . Weight.java
for k in candidate base base candidate; do
 taskset -c 4,5 "$J/java" -Xmx750m -cp "$k.jar:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Weight frozen.json 6 >>weight-$k.log
done
