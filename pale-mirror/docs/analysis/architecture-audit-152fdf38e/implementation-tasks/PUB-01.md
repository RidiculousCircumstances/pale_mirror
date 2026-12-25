# PUB-01 · Разделить обработчики публикаций финансов и торговли

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость TR-01.

createReceive:1061–1481 объединяет независимые обработчики. На :1176–1204 порядок обновления и рассылки различен.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SecurityOwners.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyGraph.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/TradeOwnerState.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyGraphTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/GroupTradeJourneyTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3DeferredTradeCrewTest.java`

## Порядок

1. В тестовом контуре владельцев записать уведомления первой публикации, повтора, новой квитанции, изменения группового потребителя и закрытия старой поездки. Убедиться в доступности такого наблюдения до переноса.
2. Переместить только тела FinancePublished и TradePublished в два именованных метода того же актора. Сохранить before, проверку принятого снимка, уникальность плательщиков и получателей, оповещение старого и нового потребителя, nativeBodyChange и ready.run.
3. Не трогать TransportPublished, notifiedMissions, запуск владельцев или диспетчер. Не создавать общий обработчик событий.

## Готово, когда

Порядок, число и адресаты уведомлений для одинаковой последовательности прежние. Новый тест проверяет наблюдаемый эффект без чтения закрытых полей.

## Остановиться, если

Нет способа подтвердить последовательность сигналов или обнаружено изменение доставки уже в исходной базе. Вернуть конкретную последовательность вместо переписывания актора.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3EconomyGraphTest' --tests '*.FrontierV3DeferredTradeCrewTest'
./gradlew :pale-mirror-frontier:test --tests '*.GroupTradeJourneyTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### S402 · ISOLATE

Узлы NeoForge и владельцы. Сначала изолировать обработчики публикаций внутри актора, исключить рассылку до применения снимка.

- `FrontierV3EquipmentItemTransfer → FrontierV3ActorItemTransfer → FrontierV3PhysicalContainer → FrontierV3OperationEntityParticipant → FrontierV3ActorCarrierComposition → FrontierV3ResidentBodies → FrontierV3ResidentSecurity → FrontierV3OwnedGuard → FrontierV3OwnedEquipmentExecutor → FrontierV3EquipmentTransferOperation → FrontierV3EquipmentItemTransfer`

### H12 · ISOLATE

Разделить обработчики публикаций финансов и торговли

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SecurityOwners.java · CC 139 · касаний 37`
