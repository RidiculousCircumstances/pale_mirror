# ECO-03 · Объяснить размер партии хлеба и пшеницы

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

План 2173 исчерпал 3 пшеницы. Верхняя граница 1024 не гарантирует производство второго хлеба. См. 06-economy.md.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/HouseholdFoodDemand.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/OwnedProductionDemand.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/supply/CpSatProductionPlanning.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/supply/ProductionPortfolioChoice.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedManufacturing.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/SourceProductionRequest.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/SettlementProductionPlanning.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/HouseholdFoodDemandTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/supply/ProductionPortfolioChoiceTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/supply/ProductionChainAllocationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Зафиксировать единицы резерва, спроса, доступного топлива, труда, сроки высвобождения и занятость станции для одного resultKey. Сверить наличие полного входа, параметров и версии решателя.
2. На исходном входе и с единственным дополнительным ограничением хлеб ≥ 2 собрать статусы, значения, границы цели и выбранные партии по этапам. Воспользоваться существующим тестовым контуром портфеля. Если доступны лишь синтетические данные, явно отметить это.
3. Сверить результат до и после ProductionPortfolioChoice:162–175, затем SourceProductionRequest:38–45 и остаток после выпуска. Найти первый этап потери объёма.

## Готово, когда

Вывод различает невозможность, допустимый неоптимальный выбор, изменение после решателя и отсутствие данных. Представлена таблица двух решений либо недостающих полей.

## Остановиться, если

Нет входа или статус UNKNOWN. Нельзя менять веса, форсировать фермеров или выдавать 618 по прогнозу. Передать перечень недостающих данных.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.HouseholdFoodDemandTest' --tests '*.ProductionPortfolioChoiceTest' --tests '*.ProductionChainAllocationTest'
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3OwnedCropDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
