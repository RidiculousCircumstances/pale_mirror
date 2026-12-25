# OBS-01 · Различить причины ожидания физического запаса

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

В окне 13 164 различных ID, неизвестна судьба активных счетов.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedResourceObservation.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PersistentHost.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedLogisticsPlanning.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationOwnerState.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3LogisticsPlanningDemandTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ResourceStockColdRecoveryTest.java`

## Порядок

1. В OwnedResourceObservation:118–133 разделить причины в порядке текущих проверок. Оставить основной reason и дедупликацию переходов. Добавить отдельный тест класса наблюдения в neoforge.
2. В рамках существующего обхода учитывать снятие счёта, успешное чтение и вытеснение диагностической записи раздельно. Не создавать неограниченную историю ID и полный скан на каждом тике.
3. Проверить COLD→HOT, недоступный слот, отсутствие представления, удаление без ложного RECOVERED, переполнение карты и повтор на той же ревизии.

## Готово, когда

Число и порядок запросов к владельцу прежние. Проверка не меняет склад. В отчёте видны активные ожидания и причина завершения либо неизвестность.

## Остановиться, если

Чтобы различить исходы, нужен новый полный обход или вмешательство в authority. Ограничиться точными подпричинами.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3LogisticsPlanningDemandTest'
./gradlew :pale-mirror-frontier:test --tests '*.ResourceStockColdRecoveryTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
