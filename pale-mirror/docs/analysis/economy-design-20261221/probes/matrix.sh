set -eu
source <(head -6 run.sh)
mkdir -p trial
python3 experiment.py "$(dirname "$F")/BatchProductionPlanning.java"
"$J/javac" -proc:none -cp "$C" -d trial trial/BatchProductionPlanning.java Trial.java
echo 'case,cap,refine,work,early,total,tools,field,logs,planks'
for case in b12 a12 frozen geo; do
 if [[ $case = *12 ]];then input=(../chain-review-20261221/$case/source/choice-*/input-1.json);else input=("$B/$case.json");fi
 for pair in 0:false 1500:false 0:true 1500:true 3000:true;do
 cap=${pair%:*};refine=${pair#*:};out=trial/$case-$cap-$refine.txt
 "$J/java" -Xmx900m -DprobeCap="$cap" -Drefine="$refine" -cp "trial:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Trial "$input" 1 detail >"$out"
 python3 row.py "$out"
 done
done
