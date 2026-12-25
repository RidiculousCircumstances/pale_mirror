# ROUTE-01 · Установить единый критерий потери дороги

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

D030. Повторяются тип потери, владелец сети и разрешённые части.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierWorldPhysicalDeltaSupport.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierWorldPhysicalObservationProcess.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/PhysicalDelta.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/KnownRouteJoiningTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/RouteMaintenanceProcessTest.java`

## Порядок

1. Сравнить :103 и :78. Добавить тест обеих частей ROUTE_SURFACE и ROUTE_FOUNDATION, чужого субъекта, отсутствующего target и другого типа потери.
2. Использовать один предикат уровня модели из процесса и модели. Не допускать зависимости модели от процесса. Сохранить порядок вызовов и отсутствие мутации.

## Готово, когда

Обе ветви одинаково принимают только известную потерю нужной сети. Проверены отрицательные варианты.

## Остановиться, если

Для доступа потребуется новый внешний контракт без принятого владельца.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.KnownRouteJoiningTest' --tests '*.RouteMaintenanceProcessTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D030 · MERGE

Требуется одно толкование KNOWN_SEMANTIC_LOSS для физического наблюдения и изменения состояния.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierWorldPhysicalDeltaSupport.java:103 isKnownRouteLoss`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierWorldPhysicalObservationProcess.java:78 isKnownRouteLoss`
