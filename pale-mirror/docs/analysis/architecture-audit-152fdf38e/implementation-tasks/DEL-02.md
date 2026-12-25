# DEL-02 · Удалить осиротевшие типы и аксессоры после сверки восстановления

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость REC-01.

Нулевые входы подтверждены поиском имён. ClosedProjectionFence содержит только закрытый конструктор и не вызываемый private rejects.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ClosedProjectionFence.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalService.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PersistentHosts.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PersistentHost.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedResourceObservation.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/FencedRecoveryStateTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationCheckpointTest.java`

## Порядок

1. Повторить git grep по полным именам в исходниках, ресурсах, инструментах, mixin и конфигурациях pack. Проверить поставляемые дополнения на статические ссылки.
2. Только после положительного доказательства REC-01 и при отсутствии входов удалить два первых файла и методы PersistentHosts:187–190, PersistentHost:252.
3. Сохранить поле, создание и вызов stockObservation.advance на 152,444. Проверить compileTestJava и отсутствие изменений fencedRecovery.lateLoad.

## Готово, когда

По каждому разрешённому символу подтверждена замена или отсутствие обязательства, наблюдение запаса по-прежнему вызывается из тика.

## Остановиться, если

Обнаружена регистрация, внешний вызов или действующий контракт, требующий этих типов.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.FencedRecoveryStateTest'
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3OperationCheckpointTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### Z096 · DELETE

Пакетный тип без входов. Дополнительно сверить внешние конфигурации

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalService.java · 4 строк`
