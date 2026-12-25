# STOCK-01 · Сопоставить завершение холодных запросов леса и шахты

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Одинаковые тела retireColdStock:1374 и :523. При отсутствии job нужно знать, гарантировано ли наличие stock.state.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedForestryWork.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedMiningWork.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SecurityOwners.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ResourceStockColdRecoveryTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/ForestryOwnerContinuationTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/AbandonedMiningToolReturnTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Проверить предусловия обоих вызывающих мест при отсутствии state. Разделить ожидание, подтверждение и отказ. Если достижимо исключение, оформить отдельный дефект до слияния.
2. Вынести чистое решение для уже прочитанного запроса, наличия текущей работы и подтверждения склада. Не передавать целиком Home. Оставить изменение карты и cargo на стороне владельцев.
3. Проверить порядок rejected → completeCold → remove и повтор тика после завершения. Не совмещать retireColdTools.

## Готово, когда

Два владельца используют одну проверку только при совпадающей семантике. Подтверждённый груз не отклоняется повторно.

## Остановиться, если

Один владелец допускает отсутствующую публикацию и второй нет, либо абстракция сложнее исходных двух проверок. Тогда оставить копии.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.ResourceStockColdRecoveryTest' --tests '*.AbandonedMiningToolReturnTest'
./gradlew :pale-mirror-neoforge:test --tests '*.ForestryOwnerContinuationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D076 · INVESTIGATE

Завершение холодной поставки, проверить неизвестное состояние склада.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedForestryWork.java:1374 retireColdStock`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedMiningWork.java:523 retireColdStock`

### D077 · INVESTIGATE

Та же пара владельцев, но предмет подтверждает last.request. Проверять отдельно от груза, общей функции с грузом не делать.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedForestryWork.java:1383 retireColdTools`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedMiningWork.java:532 retireColdTools`
