# DIAG-01 · Изолировать чтение торговой диагностики

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Строки 411–708 содержат четыре метода отчётности и два одинаковых блока описания источников.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedTrade.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ServerDiagnostic.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyGraph.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TradeDiagnosticBudgetTest.java`

## Порядок

1. Зафиксировать набор и типы полей на 0, 32, 33 запросах, unknown и pending. Проверить реальный JSON помимо jsonTree.
2. Перенести sourceRequests, diagnostic, productionModel, stockExecution в пакетный FrontierV3TradeDiagnostic. Обновить ServerDiagnostic:77,81 и найденные ссылки. Оставить exchangeFacts в OwnedTrade и квалифицировать вызов около 497.
3. Свести блоки 432–434 и 556–558 в запись общего заголовка. Передавать List.of() и реальных работников соответственно. Одна константа 32, отдельный лимит 8 для работ.

## Готово, когда

Семантическое сравнение старого и нового JSON проходит на обеих ветках, порядок выборки прежний, нет новых чтений владельцев.

## Остановиться, если

Обнаружена зависимость от состояния экземпляра или снимки считываются в другие моменты.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3TradeDiagnosticBudgetTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H10 · ISOLATE

Изолировать чтение торговой диагностики

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedTrade.java · CC 72 · касаний 53`
