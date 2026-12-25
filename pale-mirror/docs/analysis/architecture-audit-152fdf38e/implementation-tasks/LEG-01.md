# LEG-01 · Проследить замену четырёх пакетных проверок

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Нулевые входы для Z015 и трёх проверок адаптера. Даже изолированный валидатор может указывать на утраченный контроль.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierHiveActorSlots.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RelationshipInspection.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceFieldOwnership.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SceneBehaviorRegistration.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/HiveTerritoryPerceptionProcessTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3FieldSelectionsTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Для каждого типа найти последнего вызывавшего через git log -S по имени и текущего владельца того же факта. Сравнить контракт при отсутствующем акторе, чужом поле, неполном наборе видов сцены и пустой проекции отношений.
2. Если проверка заменена и её поведение покрыто, убрать только оболочку. Если обязательство потеряно, зафиксировать минимальный отрицательный пример.

## Готово, когда

Для каждого типа есть пара прежнего и текущего пути с результатом. Удаление только при доказанной замене.

## Остановиться, если

Нет эквивалента или история не устанавливает, отменено ли требование.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.HiveTerritoryPerceptionProcessTest'
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3FieldSelectionsTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### Z015 · INVESTIGATE

Нет прямого входа. Проверить замену проверки или вычисления по смыслу

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierHiveActorSlots.java · 59 строк`

### Z104 · INVESTIGATE

Нет прямого входа. Проверить замену проверки или вычисления по смыслу

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RelationshipInspection.java · 16 строк`

### Z106 · INVESTIGATE

Нет прямого входа. Проверить замену проверки или вычисления по смыслу

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceFieldOwnership.java · 22 строк`

### Z110 · INVESTIGATE

Нет прямого входа. Проверить замену проверки или вычисления по смыслу

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SceneBehaviorRegistration.java · 24 строк`
