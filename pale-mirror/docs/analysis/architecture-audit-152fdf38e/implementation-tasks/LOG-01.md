# LOG-01 · Изолировать решение о приёмке материалов

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Home.receivingCapacity:759–782 возвращает пару Readiness и Receiving. Рядом у onward другие правила отсутствующей публикации.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedLogistics.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/LogisticsReview.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ReceivingContinuationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CargoReceivingRulesTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/StationSupplyOrderTest.java`

## Порядок

1. Зафиксировать таблицу для отсутствующей записи, конфликта, HOT, COLD без замера, занятости, нехватки и WAIT_FOR_CAPACITY.
2. Вынести чистый выбор в пакетный FrontierV3ReceivingCapacity. Передавать существующее чтение и ленивые поставщики capture и решения о топливе. Сохранить применение после REACHABLE для TAKE и материалов:531–540.
3. Проверить отсутствие лишних вызовов и неизменность onward и wake:784–829.

## Готово, когда

Здесь отсутствие записи и конфликт дают UNAVAILABLE. Ожидание публикации отличается от ожидания места, следующий сигнал сохранён.

## Остановиться, если

Требуется объединить отдельную ветвь :813–816 или читать данные заранее.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3ReceivingContinuationTest' --tests '*.CargoReceivingRulesTest'
./gradlew :pale-mirror-frontier:test --tests '*.StationSupplyOrderTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H07 · ISOLATE

Изолировать решение о приёмке материалов

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedLogistics.java · CC 155 · касаний 21`
