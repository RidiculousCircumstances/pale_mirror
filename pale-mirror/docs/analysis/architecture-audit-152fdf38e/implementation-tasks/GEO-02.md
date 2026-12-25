# GEO-02 · Унифицировать геометрию генераторов по одной функции

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

D093–096. Ограничиться pale-mirror-visuals. Этот модуль вне основного JAR поставки.

## Исходники и проверки

- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/FrontierGenesisCompiler.java`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/SettlementGenesisCompiler.java`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/FrontierRegionPlanner.java`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/MineSurfaceLayout.java`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/MineSurfaceGenesisCompiler.java`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/SettlementLayoutGeometry.java`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/StructuralPerimeterPlanner.java`
- `pale-mirror-visuals/src/test/java/io/farfrontier/palemirror/visuals/genesis/FrontierRegionPlannerTest.java`
- `pale-mirror-visuals/src/test/java/io/farfrontier/palemirror/visuals/genesis/MineUndergroundLayoutTest.java`
- `pale-mirror-visuals/src/test/java/io/farfrontier/palemirror/visuals/genesis/SettlementLayoutPlannerTest.java`
- `pale-mirror-visuals/src/test/java/io/farfrontier/palemirror/visuals/genesis/DeterministicGenesisWorkersTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Брать одну группу за сессию. Для distanceFrom извлечь footprint из двух разных типов плана и проверить границу фундамента, для local четыре ориентации, для fence все палитры, для raster стыки и направление сегментов.
2. Сверить одинаковый порядок координат и типы входов. Использовать существующую геометрическую утилиту, если это не меняет слой. Отдельно оставить выбор палитры.
3. Сравнить списки в исходном порядке, включая дубли и вырожденный сегмент, на одном seed.

## Готово, когда

Есть самостоятельное решение по каждой группе. Растр и последовательность генерации идентичны.

## Остановиться, если

Обнаружены разные конвенции осей или генерация затрагивает обязательный порядок мира.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-visuals:test --tests '*.FrontierRegionPlannerTest' --tests '*.MineUndergroundLayoutTest' --tests '*.SettlementLayoutPlannerTest' --tests '*.DeterministicGenesisWorkersTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D093 · INVESTIGATE

Проверить единые правила координат, растеризации и палитры между генераторами. Не смешивать разные модули.

- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/FrontierGenesisCompiler.java:245 distanceFrom`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/SettlementGenesisCompiler.java:233 distanceFrom`

### D094 · INVESTIGATE

Проверить единые правила координат, растеризации и палитры между генераторами. Не смешивать разные модули.

- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/FrontierRegionPlanner.java:283 local`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/MineSurfaceLayout.java:77 local`

### D095 · INVESTIGATE

Проверить единые правила координат, растеризации и палитры между генераторами. Не смешивать разные модули.

- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/MineSurfaceGenesisCompiler.java:156 fence`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/SettlementGenesisCompiler.java:432 fence`

### D096 · INVESTIGATE

Проверить единые правила координат, растеризации и палитры между генераторами. Не смешивать разные модули.

- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/SettlementGenesisCompiler.java:367 raster`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/SettlementLayoutGeometry.java:169 raster`
- `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/genesis/StructuralPerimeterPlanner.java:100 raster`
