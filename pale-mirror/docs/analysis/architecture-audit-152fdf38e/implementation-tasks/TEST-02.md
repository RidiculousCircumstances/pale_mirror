# TEST-02 · Разобрать зависимость двух проверок от времени

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

В первом тесте System.gc и sleep(10), во втором advanceReady и sleep(1). Причины ожидания различаются.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/navigation/HierarchicalPedestrianSearch.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianLocalRouteReuseTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianSharedPreparationTest.java`

## Порядок

1. Прочитать условия выхода и пределы попыток. Для подготовки ждать наблюдаемый сигнал готовности с конечным сроком и сохранением pump. Для GC проверить, проверяется ли именно освобождение ссылки.
2. Использовать очередь ссылок только если она доказывает тот же факт. Не гарантировать сборку мусора таймером. Сохранить реальную асинхронность.

## Готово, когда

Тайм-аут содержит причину, ожидание ограничено. При невозможности замены сохранён исходный тест с обоснованием.

## Остановиться, если

Нужна подмена реального планировщика или исчезает проверка освобождения памяти.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.PedestrianLocalRouteReuseTest' --tests '*.PedestrianSharedPreparationTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### [tests](../handoff/tests.tsv)

Обрабатывать по одному файлу или одной группе с одинаковым хешем.
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianLocalRouteReuseTest.java` 
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianSharedPreparationTest.java` 
