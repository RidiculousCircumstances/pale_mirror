# CYCLE-02 · Отделить чтение расхода поля и шахты от оценки инструмента

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

S1535 имеет вызов visiblyLost:318 и обратные чтения :26,66–76. В S1507 проверить отдельно путь через MiningWorkReview.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationProductionRequests.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationToolSupport.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/MiningSourceOpportunity.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ExtractionOwnerState.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/MiningWorkReview.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/MiningProductionRequests.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/MiningToolSupport.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationStaffingScopeTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/MiningToolRenewalTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/OwnedMiningSourceSelectionTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Для поля выделить чистое чтение read, remaining, pendingOutput, harvests и pendingHarvests из действующего снимка. ToolSupport должен получать факты без вызова пересчёта допуска.
2. Сохранить прежние внешние сигнатуры при необходимости. Проверить неучтённый выпуск, новую квоту, износ и отсутствующую публикацию.
3. Для шахты зафиксировать отдельно MiningSourceOpportunity → ExtractionOwnerState → MiningWorkReview → OwnedMiningWork → MiningSourceOpportunity. Переносить только подтверждённую аналогичную обратную ссылку отдельным изменением.

## Готово, когда

Сверены остаток и число использований. Нет нового хранилища, рекурсивного прогноза и переноса логики поля в шахту.

## Остановиться, если

Перенос меняет момент чтения или требует общей модели профессий. Отложить соответствующую ветку.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.CultivationStaffingScopeTest'
./gradlew :pale-mirror-frontier:test --tests '*.MiningToolRenewalTest' --tests '*.OwnedMiningSourceSelectionTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### S1507 · INVESTIGATE

Проверить границу между расчётом доступности добычи, состоянием задания и инструментом.

- `MiningSourceOpportunity → ExtractionOwnerState → MiningWorkReview → OwnedMiningWork → MiningSourceOpportunity`

### S1535 · INVESTIGATE

Проверить зависимость между допуском выращивания и поддержкой инструментом, не плодить повторный прогноз.

- `CultivationProductionRequests → CultivationToolSupport → CultivationProductionRequests`
