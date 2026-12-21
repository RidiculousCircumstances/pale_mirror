set -eu
J=$HOME/.gradle/jdks/eclipse_adoptium-22-amd64-linux.2/bin
C=$(tr ':' '\n' < ../production-search-20261220/classpath.txt |grep -E '(\.jar$)'|paste -sd: -)
P=io.farfrontier.palemirror.frontier.v3.model.supply
"$J/javac" -proc:none -cp "renewal.jar:$C" -d . Trial.java Weight.java Geo.java Northwatch.java
for k in renewal;do
 for input in frozen geo zero;do
 "$J/java" -Xmx750m -cp ".:$k.jar:$C" $P.Trial "$input.json" 1 show >"$k-$input-trials.log"
 grep -v '^CPU' "$k-$input-trials.log" >"$k-$input-releases.log"
 if [ "$k" = renewal ];then cmp candidate-"$input"-releases.log renewal-"$input"-releases.log;fi
 done
done
for input in frozen geo zero;do taskset -c 4,5 "$J/java" -Xmx750m -cp ".:renewal.jar:$C" $P.Geo "$input.json" 9 >"renewal-$input.log";done
taskset -c 4,5 "$J/java" -Xmx750m -cp ".:renewal.jar:$C" $P.Weight frozen.json 6 >weight-renewal.log
