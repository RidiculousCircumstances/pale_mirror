# SAT-01 · Отделить ограничения переноса тепла

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

В одном классе находятся построение рабочих событий и перенос тепла. Сохранять модель решателя неизменной.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/supply/CpSatProductionPlanning.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/supply/CpSatLabourEnvelope.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/supply/ProductionBatchSchedulingTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/supply/ProductionChainAllocationTest.java`

## Порядок

1. Зафиксировать связи по станциям, сроку и рангу на тестах 26,37,103 и 528,536. Проверить две станции и недопустимый интервал.
2. Перенести данные 27–29,41–48 и операции 214–223,292–307,315–341,1545–1551 в пакетный CpSatHeatTransfers. Оставить один строитель модели. Передавать ID события, станцию, даты и выражения.
3. Сохранить порядок создания ограничений, различие полной и ослабленной оценки и чтение выбранного HeatTransfer. Не менять параметры поиска.

## Готово, когда

Для контрольных входов совпадают ограничения, допустимость, тепло и целевая стоимость. Недопустимый межстанционный перенос отклоняется.

## Остановиться, если

Нужно менять порядок переменных, ранги или целевую функцию. Не смешивать с ECO-03.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.ProductionBatchSchedulingTest' --tests '*.ProductionChainAllocationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H03 · ISOLATE

Отделить ограничения переноса тепла

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/supply/CpSatProductionPlanning.java · CC 54 · касаний 46`
