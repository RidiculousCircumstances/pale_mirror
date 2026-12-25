# DEL-01 · Убрать две неиспользуемые приватные перегрузки

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

В private.tsv у routeAdvice и labour() отсутствуют входы. Похожие методы активно вызываются.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RouteNavigation.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/OwnedProductionDemand.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RouteNavigationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/SingleHotNavigationArchitectureTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/OwnedProductionDemandTest.java`

## Порядок

1. Проверить точное слово routeAdvice и вызовы labour без аргументов, включая method references, тесты и строки reflection.
2. Удалить только RouteNavigation:271–274 и OwnedProductionDemand:1934. Сохранить RouteAdvice, routePlan с waterCrossing и labour(List) на 1935.
3. Проверить вызовы labour на 874,1811 и routePlan на 255,325.

## Готово, когда

Нет ссылок на старые сигнатуры. Расчёт труда и выбор пути прежние.

## Остановиться, если

Есть внешний поиск имени либо вызов через ссылку на метод.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3RouteNavigationTest' --tests '*.SingleHotNavigationArchitectureTest'
./gradlew :pale-mirror-frontier:test --tests '*.OwnedProductionDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### P007 · DELETE

Подтверждена точная сигнатура. Сохранить рабочие альтернативы

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/OwnedProductionDemand.java:1934`

### P031 · DELETE

Подтверждена точная сигнатура. Сохранить рабочие альтернативы

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RouteNavigation.java:272`
