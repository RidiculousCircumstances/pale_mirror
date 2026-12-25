# PRV-03 · Очистить закрытые вспомогательные методы сценариев

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

В матрице P014–015, P023–025, P032–033. Все семь методов закрытые и не зарегистрированы как GameTest.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ClinicalGameTests.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxCursorGameTests.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SoilPreparationGameTests.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/client/FrontierV3TestPilotClient.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/client/FrontierV3TestPilotScenarioTest.java`

## Порядок

1. Повторить поиск имён методов, включая src/pilot, файлы сценариев и ссылки на методы. Сохранить перечень @GameTest и регистрацию классов.
2. Удалять только private по дескриптору из матрицы. Сверить число и имена точек входа, выполнить также ./gradlew :pale-mirror-neoforge:compilePilotJava.

## Готово, когда

Состав зарегистрированных сценариев и вызовов пилота не меняется.

## Остановиться, если

Метод указан во внешнем сценарии или обнаружена регистрация через аннотацию.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3TestPilotScenarioTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### P014 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ClinicalGameTests.java:43`

### P015 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ClinicalGameTests.java:48`

### P023 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxCursorGameTests.java:64`

### P024 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxCursorGameTests.java:73`

### P025 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GrayboxCursorGameTests.java:68`

### P032 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SoilPreparationGameTests.java:83`

### P033 · DELETE

Отсутствуют внутренние ссылки на точную сигнатуру и найденные вызовы через reflection. Сверить текущий код перед удалением.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/client/FrontierV3TestPilotClient.java:714`
