# ECO-01 · Доказать или исключить повторное использование OrderId

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск высокий · зависимость —.

admit:71 пропускает знакомый ключ. observe:96 сверяет количество. Историческая авария не имеет доказанной причины.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionExecutionProgramme.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/StationSupplyPlanning.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/StationSupplyOrder.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/SettlementProductionPlanning.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionStationOwnerState.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionStationOwnerTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. В ProductionStationOwnerTest рядом с 235–260 проверить точный повтор, 1→2, 2→1, другой рецепт, existing без charge и второй ремонт того же предмета.
2. Провести цепочку choose → admit → квитанция → новая подготовка до записи supply при прежней revision → фактическая операция → observe. Сравнить с уже записанной supply и sameDispatch.
3. Проследить оба места принятия в OwnedProductionAllocation:466–474,633–657. Записать ключ, старую и новую партию, recipe, выход на партию, факт привязки и поколение. Искусственную пару проверить отдельно.

## Готово, когда

Есть воспроизводимая достижимая последовательность или указан конкретный запрещающий guard и оставшиеся альтернативы. До этого промышленный код не менять.

## Остановиться, если

Не удалось получить полную реальную цепочку. Не объявлять причину аварии найденной по тесту API.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.ProductionStationOwnerTest'
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3OwnedCropDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
