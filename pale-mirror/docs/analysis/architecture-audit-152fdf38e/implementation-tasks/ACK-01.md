# ACK-01 · Свести подтверждение операции в журнале

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

D074. Повторяется find → closeOwner → forgetCheckpoint по точному UUID.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedFieldEffect.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedForestryEffect.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedMiningEffect.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationLedger.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationLedgerTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationCheckpointTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationOwnerContinuationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/ForestryOwnerContinuationTest.java`

## Порядок

1. Закрепить результат на существующем билете, повторе, отсутствующем билете и после восстановления.
2. Вынести одну пакетную операцию журнала для трёх вызовов. Условие find и порядок закрытия и удаления checkpoint сохранить, владельцы по-прежнему выбирают момент вызова.
3. Проверить также путь прерывания между закрытием и удалением.

## Готово, когда

Неизвестный билет не создаётся. Никакой иной билет не закрывается. Повтор безопасен.

## Остановиться, если

У контекстов разные гарантии срока хранения либо изменяется момент квитанции.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3OperationLedgerTest' --tests '*.FrontierV3OperationCheckpointTest' --tests '*.CultivationOwnerContinuationTest' --tests '*.ForestryOwnerContinuationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D074 · MERGE

Одинаковая квитанция в журнале операций для трёх типов работы.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedFieldEffect.java:212 acknowledge`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedForestryEffect.java:96 acknowledge`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedMiningEffect.java:93 acknowledge`
