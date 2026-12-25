# REF-01 · Свести таблицы ёмкости эталонной модели

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

D006. В трёх местах одна таблица double для ReferenceOrganKind.

## Исходники и проверки

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceBioformMovement.java`
- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionInteraction.java`
- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionMetabolism.java`
- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceOrganKind.java`
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceBioformMovementTest.java`
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionInteractionTest.java`
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionMetabolismTest.java`
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceCanonicalStateFullTest.java`

## Порядок

1. Зафиксировать соответствие всех значений перечисления исходным константам. Перенести таблицу в один пакетный расчёт рядом с видом органа.
2. Перевести три чтения без изменения последовательности расчётов. Не переносить типы reference в V3.

## Готово, когда

У всех вариантов совпадают значения и результаты детерминированной симуляции.

## Остановиться, если

Хотя бы один контекст имеет отдельное правило по продуктовой спецификации. Не объединять.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-domain:test --tests '*.ReferenceBioformMovementTest' --tests '*.ReferenceInfectionInteractionTest' --tests '*.ReferenceInfectionMetabolismTest' --tests '*.ReferenceCanonicalStateFullTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D006 · MERGE

Три таблицы ёмкости одного ReferenceOrganKind могут расходиться при добавлении вида.

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceBioformMovement.java:128 storage`
- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionInteraction.java:172 storage`
- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionMetabolism.java:145 storage`
