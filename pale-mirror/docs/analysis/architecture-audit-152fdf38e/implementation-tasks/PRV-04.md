# PRV-04 · Исключить недействующие локальные кэши

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

P017, P020 и P022. Методы привязаны к собственным полям, которые нельзя оставить без проверки.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatExecutor.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ExtractionWorksiteOwner.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ForestryWorksiteOwner.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatDecisionsTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteCustodyIndexTest.java`

## Порядок

1. Сверить все чтения и инициализацию DecisionEpoch и DECISIONS:17–18, полей у custody:51,25. Проверить побочные эффекты конструкторов.
2. При отсутствии иных входов убрать методы вместе с исключительно их полями. Разделить по владельцам. Не удалять CombatDecisions, WorksiteCustodyIndex и их тесты.
3. Повторить анализ входящих ссылок для ставших изолированными типов после сборки.

## Готово, когда

Нет лишних выделений и висящих ссылок, остальные экземпляры сохранены.

## Остановиться, если

Инициализатор регистрирует сервис, поле разделяется или нужно переносить close.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3CombatDecisionsTest' --tests '*.FrontierV3WorksiteCustodyIndexTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### P017 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением. Проверить связанное поле и его инициализацию.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3CombatExecutor.java:20`

### P020 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением. Проверить связанное поле и его инициализацию.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ExtractionWorksiteOwner.java:52`

### P022 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением. Проверить связанное поле и его инициализацию.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ForestryWorksiteOwner.java:26`
