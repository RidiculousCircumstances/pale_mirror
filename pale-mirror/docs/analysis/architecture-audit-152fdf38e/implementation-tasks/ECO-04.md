# ECO-04 · Развести в диагностике лимит программы и остаток поля

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость DIAG-01.

В снимке 2173 remaining поля равен 3 при remainingOutputItems 0. Публикации независимы.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedTrade.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionExecutionProgramme.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationProductionRequests.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TradeDiagnosticBudgetTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`

## Порядок

1. Использовать выделенный DIAG-01 помощник. Сохранить текущие ключи и добавить явный признак происхождения каждого остатка и последовательность согласованного плана, только если согласовано расширение JSON.
2. Считать состояние источника через существующую проекцию владельца. Не списывать выпуск второй раз и не удалять прогнозные пределы.
3. Проверить 3/3, частичную поставку, ожидающее подтверждение, разные ревизии и отсутствующую публикацию.

## Готово, когда

Потребитель различает неизвестный и нулевой остаток. Старые ключи и ограничения объёма сохранены. План и запреты не меняются.

## Остановиться, если

Внешний читатель требует точной схемы. В таком случае дать только словарь интерпретации полей.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3TradeDiagnosticBudgetTest' --tests '*.FrontierV3OwnedCropDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
