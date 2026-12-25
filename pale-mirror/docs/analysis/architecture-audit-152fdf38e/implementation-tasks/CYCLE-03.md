# CYCLE-03 · Разделить общий вход и координацию станционного review

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

S1467. Два помощника принимают SettlementProductionReview.Input, координатор вызывает их, а Maintenance на 50 передаёт relinquish в Equipment.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionEquipmentReview.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionMaintenanceReview.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/SettlementProductionReview.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionStationOwnerTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/supply/ProductionContinuationAllocationTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Проверить, является ли обратная ссылка только типом вложенного Input. Составить перечень реально прочитанных полей для advance и relinquish.
2. Если это только тип и нет чрезмерного расширения поверхности, вынести неизменяемую проекцию в отдельный пакетный тип. Оставить публичный вход координатора и единственную реализацию relinquish.
3. Проверить исчезнувшую бронь, передачу инструмента в ремонт и прерывание работы.

## Готово, когда

Одна ответственность за освобождение, нет двойного действия. Если требуется дублировать большой Input, оставить исходное сцепление и записать причину.

## Остановиться, если

Результатом станет ещё одна изменяемая модель состояния, изменение формата или рост числа преобразований без устранения поведения.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.ProductionStationOwnerTest' --tests '*.ProductionContinuationAllocationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### S1467 · INVESTIGATE

Разобрать передачу решения обслуживания между оборудованием, ремонтом и общим review.

- `ProductionEquipmentReview → SettlementProductionReview → ProductionEquipmentReview`
