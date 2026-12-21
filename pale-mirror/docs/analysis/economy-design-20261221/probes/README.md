# Повтор на машине измерения

Использовать отдельный пустой каталог с копиями этих файлов под /home/rd/proj/pale-mirror-work и JDK 22, Implementation на 37b4ac376. Соседние рабочие каталоги production-chain-20261221, chain-review-20261221 и production-search-20261220 содержат исходные пакеты, классы early14 и classpath. Команды создают только локальные варианты классов. Не добавлять их в серверную сборку.

```bash
export PYTHONPATH=../production-chain-20261221:../food-after-20261221
bash run.sh >repeats.log
bash instrument.sh
bash matrix.sh >matrix.csv
bash fuel.sh >fuel.csv
bash station-test.sh >tie.log
python3 capacity.py
python3 days.py
```

Два последних скрипта читают локальную Observatory и зависят от сохранности интервала B без последующих откатов. Первичные результаты сохранены в отчёте. Сравнивать значения выпусков и счётчиков, не время CPU. Нужен тот же экспорт CLI. Сценарий с перестановкой использует класс early14 из предыдущего исследования. Варианты классов загружаются из отдельных каталогов в начале classpath. Без параметров refine и probeCap класс trial воспроизводит штатную очередь. Архив эксперимента находится в /home/rd/proj/pale-mirror-work/economy-design-20261221.
