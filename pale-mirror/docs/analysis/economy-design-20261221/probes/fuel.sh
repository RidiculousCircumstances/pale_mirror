set -eu
source <(head -6 run.sh)
mkdir -p noLogs logsFirst
for mode in noLogs logsFirst;do
 if [ "$mode" = noLogs ];then code='choices.removeIf(e -> e.getKey().endsWith("_log"));';else code='choices.sort(Comparator.comparing(e -> !e.getKey().endsWith("_log")));';fi
 sed "/Collections.rotate(choices, -variant/a\        $code" "$(dirname "$F")/BatchProductionSchedule.java" >"$mode/BatchProductionSchedule.java"
 "$J/javac" -proc:none -cp "$C" -d "$mode" "$mode/BatchProductionSchedule.java"
 for case in b12 a12 frozen geo;do
 if [[ $case = *12 ]];then input=(../chain-review-20261221/$case/source/choice-*/input-1.json);else input=("$B/$case.json");fi
 out=$mode/$case-0-$mode.txt
 "$J/java" -Xmx850m -cp "$mode:trial:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Trial "$input" 1 detail >"$out"
 python3 row.py "$out"
 done
done
