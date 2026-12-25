# PRV-05 · Убрать пять закрытых помощников адаптера

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

P018–019, P021, P029–030. Изоляция подтверждена для конкретных сигнатур.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatExecutor.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ControlledMobMotion.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ForestryWorksiteOwner.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PlayerNativeInputs.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteLedger.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ControlledMobMotionBoundsTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteLedgerPersistenceTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/ForestryOwnerContinuationTest.java`

## Порядок

1. Разделить по файлам. Перед удалением проверить перегрузку trace:109 против активной :104, шестипараметрический execute и точные сигнатуры остальных трёх.
2. Удалить только методы матрицы, сохранить формат адресации, обработку входа и активные ветки. Не менять вспомогательные типы.

## Готово, когда

Компилируются основные и тестовые исходники, схема хранения прежняя.

## Остановиться, если

Символ поставляется через mixin, отладочный интерфейс либо отражение. Пропустить его.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3ControlledMobMotionBoundsTest' --tests '*.FrontierV3ResourceSiteLedgerPersistenceTest' --tests '*.ForestryOwnerContinuationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### P018 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatExecutor.java:110`

### P019 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ControlledMobMotion.java:778`

### P021 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ForestryWorksiteOwner.java:97`

### P029 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PlayerNativeInputs.java:97`

### P030 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteLedger.java:108`
