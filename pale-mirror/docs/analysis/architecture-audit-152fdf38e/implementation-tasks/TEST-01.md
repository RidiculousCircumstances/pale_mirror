# TEST-01 · Снять зависимость проверок от внутренней структуры

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Шесть тестовых файлов зависят от приватных имён. PilotAccessorAbiTest проверяет сами сигнатуры, его оставить.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedGroupTradePlanning.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedLogistics.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianCertifiedRegionTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3DeferredTradeCrewTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3LogisticsPlanningDemandTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SupplyWaitIdentityTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TradePlanningStartupTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/client/FrontierV3HarvestObservationScopeTest.java`

## Порядок

1. Один тест за изменение. Записать внешнее последствие каждого reflective вызова. Для recentEvictions проверять прежнее вытеснение и повторное использование. Для экипажа — фактическое продолжение очереди. Для логистики — выбранную партию. Для двух advance — регистрацию ожидания и момент повторного чтения.
2. Перед заменой проверить, что прежний дефект наблюдаем через действующий вход. Использовать существующий пакетный вход или отдельное чистое вычисление без раскрытия внутренних полей.
3. Если внешнего наблюдения нет, оставить существующую проверку и записать охраняемый инвариант.

## Готово, когда

Для каждого чтения сопоставлены сценарий и исключаемый дефект. Нет расширения production API только ради теста.

## Остановиться, если

Замена ослабляет отрицательный случай, контроль бюджета или порядок пробуждений.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.PedestrianCertifiedRegionTest'
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3DeferredTradeCrewTest' --tests '*.FrontierV3LogisticsPlanningDemandTest' --tests '*.FrontierV3SupplyWaitIdentityTest' --tests '*.FrontierV3TradePlanningStartupTest' --tests '*.FrontierV3HarvestObservationScopeTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### [tests](../handoff/tests.tsv)

Обрабатывать по одному файлу или одной группе с одинаковым хешем.
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianCertifiedRegionTest.java` 
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3DeferredTradeCrewTest.java` 
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3LogisticsPlanningDemandTest.java` 
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SupplyWaitIdentityTest.java` 
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TradePlanningStartupTest.java` 
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/client/FrontierV3HarvestObservationScopeTest.java` 
