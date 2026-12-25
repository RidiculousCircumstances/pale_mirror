# NAV-02 · Использовать один предикат повреждённого ребра

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Сопоставить проверку DamagedTree:181–182 с диагностическим проходом :501–505.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/navigation/HierarchicalPedestrianSearch.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianKnowledgeContinuationTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianRegionalInvalidationTest.java`

## Порядок

1. Вынести общий чистый damaged для shortcut через covered и affected, для обычного ребра сохранить направление canTraverse(exit,entrance).
2. Оставить оба полных прохода, обработку refused, измерение работы, лимит и восстановление курсора на 509,517–518. Не выполнять досрочный выход.
3. Проверить окно в единицу работы, обход альтернативы, закрытый проход и shortcut.

## Готово, когда

Одинаковы итог, доказательства зависимостей и позиция продолжения при прерывании.

## Остановиться, если

Нельзя сохранить порядок чтений или переход зависит от стороны поиска.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.PedestrianKnowledgeContinuationTest' --tests '*.PedestrianRegionalInvalidationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### S3516 · RETAIN

Геометрия, кэши и переходы навигации. Сохранить локальную связность, отдельно упростить предикат проверки повреждения.

- `PedestrianBoundaryCrossings → PedestrianRegion → PedestrianDepartureTopology → PedestrianRegionCache → PedestrianRegionFrontiers → PedestrianBoundaryCrossings`

### H01 · ISOLATE

Использовать один предикат повреждённого ребра

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/navigation/HierarchicalPedestrianSearch.java · CC 226 · касаний 43`
