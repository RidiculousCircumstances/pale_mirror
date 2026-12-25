# ITEM-01 · Зафиксировать единое правило повторного наблюдения

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Четыре Pending.accepts имеют одинаковое дерево метода. Структура records и пути закрытия различны.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentContainerMove.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentGroundLoss.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentGroundPickup.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentPlayerToss.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentContainerMoveRecoveryTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentGroundLossRecoveryTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentGroundPickupRecoveryTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentPlayerTossRecoveryTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentCreativePickupRecoveryTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Проверить первый ответ, точный повтор, чужой request, переход AMBIGUOUS при совпадающих operation, nativeTicket, nativeFingerprint и по одному отличию каждого поля.
2. Если в существующем типизированном контракте есть все поля, вынести только разрешение уточнения неоднозначного ответа. Сохранить сравнение конкретного request в каждом Pending.
3. Не переносить логику retired, creative discard и закрытия владения. Если потребовались Object, отражение или дополнительные контейнеры, оставить проверенные повторы.

## Готово, когда

Одинаковый набор разрешений на повтор, нет расширения допуска. Разделённые типы по-прежнему проверяются компилятором.

## Остановиться, если

Сходство только текстовое. Предпочесть явный отказ от объединения.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.EquipmentContainerMoveRecoveryTest' --tests '*.EquipmentGroundLossRecoveryTest' --tests '*.EquipmentGroundPickupRecoveryTest' --tests '*.EquipmentPlayerTossRecoveryTest' --tests '*.EquipmentCreativePickupRecoveryTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D045 · INVESTIGATE

Одинаковый протокол уточнения AMBIGUOUS, объединять только при сохранении точной идентичности.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentContainerMove.java:144 accepts`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentGroundLoss.java:62 accepts`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentGroundPickup.java:56 accepts`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/EquipmentPlayerToss.java:76 accepts`
