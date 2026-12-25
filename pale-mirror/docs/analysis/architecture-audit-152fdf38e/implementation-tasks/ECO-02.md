# ECO-02 · Проверять лимит до принятия изменённого заказа

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск высокий · зависимость ECO-01.

Условная правка только при доказанной подмене до записи станции.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionExecutionProgramme.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/SettlementProductionPlanning.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionStationOwnerTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/OwnedProductionDemandTest.java`

## Порядок

1. В admit перед пропуском next.containsKey сравнить привязанную станцию, рецепт и объём с разрешённым. Отдельно обработать уже существующие работы вне лимита. Разрешить точный повтор без нового списания.
2. При недопустимом изменении не публиковать новый расход, передать причину на существующий путь повторной оценки. Проверить потребителей Optional.empty в обоих местах. Исключить бесконечный повтор на том же входе.
3. Сохранить однократный возврат при меньшей фактической партии в observe, запрет возврата при исчезновении, расходы при refine и отдельную последовательность ремонта.

## Готово, когда

Сценарий ECO-01 не превышает лимит, завершается допустимым преемником. Повтор не списывает дважды, отказ не меняет расход, обе ветви продолжают работу.

## Остановиться, если

Нужно менять сохранённую идентичность, ослаблять проверку observe либо не определён следующий сигнал повторной оценки.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.ProductionStationOwnerTest' --tests '*.OwnedProductionDemandTest'
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3OwnedCropDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
