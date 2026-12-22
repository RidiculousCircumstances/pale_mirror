# Как повторить офлайн-проверку

Использован каталог /home/rd/proj/pale-mirror-work/planner-audit-20261222 с локальными скриптами анализа. Для повторения скопировать каталог рядом с оригиналом, чтобы сохранить первичные результаты. В копии выполнить команды ниже. Скрипты используют штатный декодер сохранённого входа и классы поставки без старта Minecraft. Для проверки публикаций нужны те же снимки и выгрузки в соседнем каталоге economy-recovery-1-4-20261222.

~~~bash
set -eu
export w=/home/rd/proj/pale-mirror-work
export b="$w/economy-recovery-1-4-20261222"
export q="$PWD/repeated"
mkdir -p "$q"
source ./env
sha256sum G.java "$b/R-final.jar" "$b/P02-final.jar"
"$J/javac" -proc:none -cp "$C" -d . Audit.java Details.java
python3 gen.py
python3 hybrid.py
bash run G H
bash compare
mkdir -p bench
sed '/System.err.println("AUD/d' H/BatchPortfolioPlanning.java >bench/BatchPortfolioPlanning.java
bash benchmark
for k in G H L; do
  "$J/java" -Xmx900m -XX:ActiveProcessorCount=2 -cp "$k:.:$C" "$D.Details" >"$k-details.csv" 2>"$k-details.log"
done
python3 summarize.py
python3 stability.py
python3 results.py
~~~

Контрольные SHA-256 по порядку команды sha256sum

~~~
58e4878274ec8f86d8ed810e520cab0fcc2c856337d5d448bc8a3108fca64adc
dbad09fa2237516fb902675dce56dfc7c72d7dae74175641ab26d9ef70edeb6d
c51d501e4b051d80dd53f8c699071290baadd073633fcd9738158616a9a009be
~~~

В проверке 14 используется отдельный файл validation/inputs. Из каталога validation вызвать те же классы Audit и Details для G и H с путями к классам ../G или ../H и .. . Проверить SHA-256 входа по [validation.csv](validation.csv). Результаты сравнивать по значениям критериев. Процессорное время зависит от оборудования, прогрева и нагрузки.

Для контрольных выборок стабильности использованы первые 73 снимка каждого из 12 поселений процесса R, сохранённые в snapshot. Сравнивались generation, limits и идентификаторы подготовок из stockExecution.steps. Произведённые и съеденные партии сопоставлены по наблюдаемым событиям tail-flows.json. Таблицы server.csv, repairs.csv и trade.csv — извлечения из matched-panel/panel-summary.csv и matched-flows-comparison.csv, repair-field-chains.json и trade-raw/directed-pairs.csv. Исходные события остаются в рабочих каталогах диагностики.
