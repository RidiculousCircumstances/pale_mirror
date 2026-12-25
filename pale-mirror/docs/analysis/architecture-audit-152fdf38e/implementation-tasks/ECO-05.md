# ECO-05 · Свести оценку остатка перед заменой плана

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск высокий · зависимость ECO-03.

COMPATIBLE сравнивает покрытие, URGENT защищает обеспеченный план, LOCAL_RENEWAL проверяет новую работу. Механическое объединение изменит правила.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedManufacturing.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationProductionRequests.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/MiningProductionRequests.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/supply/ProductionContinuationAllocationTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/OwnedForestrySupplyCapacityTest.java`

## Порядок

1. Составить таблицу решений по checkpoint, наличию подтверждения stock, живой операции, обещанному заказу, урожаю, изменению скорости, смене поля и доступности инструмента.
2. Вынести общие факты одного снимка из canonicalRemainder и keepsCanonicalIncumbent в чистое типизированное значение без новой изменяемой копии. Сохранить отдельные решения COMPATIBLE и URGENT. Сначала подтвердить эквивалентность.
3. Проверить LOCAL_RENEWAL с ремонтом при живой партии, исчерпании, утрате обеспечения и неизвестных данных. Решение об изменении политики вынести отдельно. Не отменять поиск до квитанции на 296–309.

## Готово, когда

Проверки отличают неизменный остаток, исчерпание, устаревший снимок и утрату обеспечения. Нет суммирования квот, у сохранённой работы есть путь завершения.

## Остановиться, если

Требуется новый приоритет хлеба перед ремонтом или неизвестна длительность блокировки. Передать таблицу для продуктового решения.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3OwnedCropDemandTest'
./gradlew :pale-mirror-frontier:test --tests '*.ProductionContinuationAllocationTest' --tests '*.OwnedForestrySupplyCapacityTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
