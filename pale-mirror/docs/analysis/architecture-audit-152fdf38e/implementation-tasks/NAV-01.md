# NAV-01 · Объединить создание цели пешего пути

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Ветви field:407–428, forest:441–462 и mine:475–496 повторяют сборку WALK после получения MovementOrder.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResidentBodyActivities.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedBodyTravel.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RouteNavigationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/CultivationOwnerContinuationTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/ForestryOwnerContinuationTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/HierarchicalPedestrianNavigationTest.java`

## Порядок

1. Зафиксировать три источника с движением к работе и к возврату инструмента, отсутствующий ресурс, смену поколения и блокировку инструмента.
2. Вынести только общую сборку Goal, ticks и ленивых passages. Передать вычисленную ревизию, адрес возврата и идентичность владельца из соответствующей ветви.
3. Сохранить проверку grant, job, toolRequest, полевое generation+1 или 1, различие endpoint и movementRevision. Читать ресурсы внутри Supplier.

## Готово, когда

Цели и момент чтения совпадают, COLD и HOT продолжают использовать общий выбор без передачи полномочий.

## Остановиться, если

Понадобился общий бизнес-интерфейс трёх владельцев или раннее чтение склада.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3RouteNavigationTest' --tests '*.CultivationOwnerContinuationTest' --tests '*.ForestryOwnerContinuationTest'
./gradlew :pale-mirror-frontier:test --tests '*.HierarchicalPedestrianNavigationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.
