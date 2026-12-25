# RAIL-01 · Согласовать отображение формы рельсов

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

D082–083. ascending и curve задают одно отображение направления для интеграции и записи маршрута.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/integration/vanilla/VanillaMinecartRailAdapter.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/world/VanillaMinecartRouteRecord.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/world/ManagedRailwayRuntimeTest.java`

## Порядок

1. Проверить системы координат, все горизонтальные пары включая перестановку, совпадение осей и ошибочные направления. Написать явную таблицу ожидаемых RailShape.
2. Перенести чистые функции в существующий доступный обоим слой NeoForge. Не объединять маршрут, хранение и размещение.
3. Сравнить результаты адаптера и записи, формат NBT оставить прежним.

## Готово, когда

Идентичные направления дают прежнюю форму либо тот же отказ. Нет новой зависимости world на integration.

## Остановиться, если

Общая точка потребует нарушить границу пакета. Сохранить проверки и оставить копии.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.ManagedRailwayRuntimeTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D082 · MERGE

Адаптер и сохранённая проекция должны выбрать одинаковую форму рельса для одного направления.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/integration/vanilla/VanillaMinecartRailAdapter.java:277 ascending`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/world/VanillaMinecartRouteRecord.java:412 ascending`

### D083 · MERGE

Адаптер и сохранённая проекция должны выбрать одинаковую форму рельса для одного направления.

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/integration/vanilla/VanillaMinecartRailAdapter.java:286 curve`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/world/VanillaMinecartRouteRecord.java:421 curve`
