set -eu
source <(head -6 run.sh)
mkdir -p inspect
sed -e '/var trial = tryRoot(state, history, goal, n);/i\                        System.err.print("probe "+variant+" "+resumed+" "+goal.item()+" "+goal.quantity()+" "+n+" "+budget.remaining+" ");' -e '/var trial = tryRoot(state, history, goal, n);/a\                        System.err.println(budget.remaining+" "+(trial!=null));' -e '/interrupted = Thread.currentThread().isInterrupted();/i\                System.err.println("limit");' "$(dirname "$F")/BatchProductionPlanning.java" >inspect/BatchProductionPlanning.java
"$J/javac" -proc:none -cp "$C" -d inspect inspect/BatchProductionPlanning.java
"$J/java" -Xmx900m -cp "inspect:$C" io.farfrontier.palemirror.frontier.v3.model.supply.Repeat ../chain-review-20261221/b12/source/choice-*/input-1.json >check.log 2>detail.log
diff check.log <(sed -n '8,12p' repeats.log)
