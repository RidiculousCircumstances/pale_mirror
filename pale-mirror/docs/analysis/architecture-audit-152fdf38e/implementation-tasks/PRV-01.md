# PRV-01 · Удалить невызываемые перегрузки модели

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость DEL-01.

P001–006 и P010–013. В матрице указаны дескрипторы JVM и первая строка исполняемого тела.

## Исходники и проверки

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceGrayboxProjection.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierGrayboxPlan.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierReadabilityPlan.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierSceneLeaseStateSupport.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/GoodsResourceValuation.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RoutePatrol.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierWorldPhysicalObservationProcess.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/GuardPatrolProcess.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/HiveTerritoryPerceptionProcess.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/StrategicObjectiveProcess.java`
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceGrayboxProjectionTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/FrontierGrayboxPlanTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/FrontierReadabilityPlanTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/StrategicObjectiveProcessTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/HiveTerritoryPerceptionProcessTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/RoutePatrolTest.java`

## Порядок

1. Разделить domain и frontier. Внутри модуля брать по одному файлу. Сверить javap -p -s с телом и поиск по имени в исходниках, тестах, ресурсах и инструментах.
2. Удалить только указанную перегрузку с отсутствующим Methodref. Особо проверить compile, contamination, copy, assess и objective. Сохранить используемые одноимённые версии.
3. Проверить оставшиеся импорты, скомпилировать тестовые и основные исходники.

## Готово, когда

Удалены только идентифицированные перегрузки. Формат проекций и обработчики не изменены.

## Остановиться, если

Есть динамический поиск по имени или несовпадение дескриптора. Исключить такой символ из серии.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-domain:test --tests '*.ReferenceGrayboxProjectionTest'
./gradlew :pale-mirror-frontier:test --tests '*.FrontierGrayboxPlanTest' --tests '*.FrontierReadabilityPlanTest' --tests '*.StrategicObjectiveProcessTest' --tests '*.HiveTerritoryPerceptionProcessTest' --tests '*.RoutePatrolTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### P001 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceGrayboxProjection.java:365`

### P002 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierGrayboxPlan.java:121`

### P003 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierReadabilityPlan.java:530`

### P004 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierSceneLeaseStateSupport.java:214`

### P005 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/GoodsResourceValuation.java:55`

### P006 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/RoutePatrol.java:218`

### P010 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierWorldPhysicalObservationProcess.java:389`

### P011 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/GuardPatrolProcess.java:225`

### P012 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/HiveTerritoryPerceptionProcess.java:98`

### P013 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/StrategicObjectiveProcess.java:413`
