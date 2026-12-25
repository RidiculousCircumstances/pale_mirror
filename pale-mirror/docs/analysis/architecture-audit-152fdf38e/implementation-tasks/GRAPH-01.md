# GRAPH-01 · Отделить чтение заявок от построения графа

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Граф менялся 34 раза за 100 коммитов. Главный риск при упрощении — потерять связь источника с фактическим обязательством.

## Исходники и проверки

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyGraph.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyGraphSnapshot.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedTrade.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyGraphTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Сопоставить sourceExecutionPursuits:95, materialCommitments:108, sourceView:236 и sourceCommitments:242. Установить, читают ли одинаковый ключ запроса на одной ревизии.
2. Зафиксировать для случая 3 из 3, ещё ожидаемого выпуска и отсутствующей публикации вершины, типы рёбер, идентичность и лимит обхода.
3. Только если один снимок вычисляется дважды в одной сборке, передать неизменяемую локальную проекцию двум потребителям. Сохранить exchangeFacts на 478. Не кэшировать между тиками.

## Готово, когда

Сопоставленные рёбра и происхождение фактов совпадают. При отсутствии повтора приложена карта чтений без изменений.

## Остановиться, если

Отличаются ревизия или смысл заявок. Нельзя создавать второго владельца или убирать трассировку.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3EconomyGraphTest' --tests '*.FrontierV3OwnedCropDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### H14 · INVESTIGATE

Отделить чтение заявок от построения графа

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyGraph.java · CC 44 · касаний 41`
