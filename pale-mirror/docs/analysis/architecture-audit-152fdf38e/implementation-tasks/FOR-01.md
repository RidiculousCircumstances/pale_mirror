# FOR-01 · Изолировать ранжирование деревьев и убрать reflection

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

sourceUsable:92–95 и rankTrees:107–137 используются в 312 и 1315. Тест на 26–30 вызывает закрытую реализацию.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedForestryWork.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ForestryDiscoveryDemandTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ForestryContactsTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/ForestryOwnerContinuationTest.java`

## Порядок

1. Сохранить примеры равной стоимости, недоступного склада, отсутствия потребности и фильтра HOT/COLD.
2. Перенести два статических вычисления в пакетный FrontierV3ForestryRanking, переключить оба вызова и заменить reflection в тесте прямым вызовом.
3. Оставить timberNeeded, лимиты подготовки и поиск пути на прежних местах. Проверить округление и порядок по TreeId.

## Готово, когда

Состав и порядок ранжирования прежние. В этом тесте нет setAccessible, публичное API не расширено.

## Остановиться, если

Ранжирование требует новой копии состояния или меняется чтение склада.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3ForestryDiscoveryDemandTest' --tests '*.FrontierV3ForestryContactsTest' --tests '*.ForestryOwnerContinuationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H05 · ISOLATE

Изолировать ранжирование деревьев и убрать reflection

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedForestryWork.java · CC 270 · касаний 24`

### [tests](../handoff/tests.tsv)

Обрабатывать по одному файлу или одной группе с одинаковым хешем.
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ForestryDiscoveryDemandTest.java` 
