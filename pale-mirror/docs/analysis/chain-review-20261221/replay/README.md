# Повтор диагностических проб

Запускать в отдельном пустом каталоге под /home/rd/proj/pale-mirror-work на машине измерения. Нужен JDK 22 и собранные классы 37b4ac376. Проверить, что путь Implementation в CONTINUITY.md всё ещё указывает на эту сборку. Исходные данные остаются локальными. Скрипты компилируют диагностические классы только в рабочем каталоге опыта.

В переменных окружения I обозначает сборку, B — соседний production-chain-20261221, E — chain-review-20261221. Для подготовки выполнить команды из каталога с копиями файлов этого приложения.

```bash
set -eu
source <(sed '/^for seq/,$d' probe.sh)
E=$W/chain-review-20261221
"$J/javac" -proc:none -cp "$C" -d . "$B/Trial.java" FuelProbe.java TwoProbe.java
pkg=io.farfrontier.palemirror.frontier.v3.model.supply
"$J/java" -cp "$C" "$pkg.FuelProbe"
"$J/java" -cp "$C" "$pkg.TwoProbe"
"$J/java" -cp "$C" "$pkg.Trial" "$B/geo.json" 1 detail >trial.log
bash probe.sh
bash replay.sh "$B/frozen.json" frozen
bash replay.sh "$E"/a12/source/choice-*/input-1.json a12
bash replay.sh "$E"/b12/source/choice-*/input-1.json b12
bash rootprobe.sh "$E"/a12/source/choice-*/input-1.json a12
bash early.sh "$E"/b12/source/choice-*/input-1.json b12
python3 exporttrials.py
```

В replay.csv baseline означает штатную очередь, простые списки добавлены после 16 в общий генератор, root ограничивает изменение конечными целями, early вставляет числа перед 16 только для конечных целей. trial означает синтетические расстояния geo.json. early — поле оценки срочного обслуживания, bakedBy12000 пересчитано по датам выхода. Входы с меткой a12 и b12 получены с разных версий. Повторы обоих выполнены кодом 37b4ac376. Для вызова Trial используется первая альтернатива из пакета. Это проверка поискового алгоритма в изоляции.
