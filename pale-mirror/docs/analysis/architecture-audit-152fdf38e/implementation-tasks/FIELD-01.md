# FIELD-01 · Изолировать переход выбора клетки

**Условно** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость FIX-01.

review:130–409 имеет CC 250. Ветка SELECT_CELL на 304–335 имеет самостоятельный результат.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationWorkReview.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationProductionRequests.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationJob.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationOwnerContinuationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationHarvestAdmissionTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationStaffingScopeTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3FieldSelectionsTest.java`

## Порядок

1. Проверить закрытую квоту с грузом и без него, посев, остаток меньше выхода клетки, устаревший курсор, частичный труд и конец смены.
2. Извлечь только тело SELECT_CELL в закрытый метод, сохранив fieldBoundary и все return, включая пустое ожидание. UUID создавать только при исходном переходе к TO_CELL.
3. Не перемещать общие проверки до ветки и начисление труда после неё. Сверить эффекты и последующее освобождение работника.

## Готово, когда

Сохранились возврат, доставка, невозможность второй ячейки при незакрытой первой и право на заработанный результат после смены.

## Остановиться, если

Для выделения требуется повторная выборка входов или меняется момент создания эффекта.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.CultivationOwnerContinuationTest' --tests '*.CultivationHarvestAdmissionTest' --tests '*.CultivationStaffingScopeTest' --tests '*.FrontierV3FieldSelectionsTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H13 · ISOLATE

Изолировать переход выбора клетки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/CultivationWorkReview.java · CC 250 · касаний 13`
