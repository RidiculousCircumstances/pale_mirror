# CAP-01 · Упростить уведомление о новой ёмкости

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

publishFood:537 и publishForecast:546 после подтверждения оповещают потребителей. В полном прогнозе между сигналами дополнительно обновляется экспорт.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomicAssessmentTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`

## Порядок

1. Проверить последовательность callbacks для отказа, неизменной еды, исчезновения экспортного товара и отсутствия trade.
2. Выделить сравнение food и пробуждение торговли в два небольших метода. Сохранить между ними экспортный diff только в publishForecast и отдельные счётчики. Не переносить чтение prior за запись.
3. Оставить selectionsChanged:561 отдельным.

## Готово, когда

При отказе нет сигналов. При успехе совпадают адресаты, порядок и кратность, ранняя еда не отзывает экспорт.

## Остановиться, если

Нельзя наблюдать порядок уведомлений. Не заменять два сигнала единым ранним вызовом.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3EconomicAssessmentTest' --tests '*.FrontierV3OwnedCropDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H09 · ISOLATE

Упростить уведомление о новой ёмкости

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java · CC 106 · касаний 71`
