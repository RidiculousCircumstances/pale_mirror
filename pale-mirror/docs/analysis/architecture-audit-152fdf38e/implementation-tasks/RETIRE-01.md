# RETIRE-01 · Согласовать позднее подтверждение физического намерения

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

D062–064. Две разные группы retirementFacts и одна трактовка lateDisposition.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierInfrastructureProcessModule.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierStrategyProcessModule.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierPopulationProcessModule.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierResourceSiteProcessModule.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/PhysicalIntentRetirementAccount.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/process/PhysicalIntentLifecycleCompositionTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/process/PhysicalIntentLifecycleArchitectureTest.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Сопоставить поля Binding и все статусы перехода для каждой семьи, проверить поздний повтор, отсутствие записи и другой epoch.
2. Сначала вынести только общее отображение статуса D064 около 168,183,111. Оставить две группы построения Binding раздельными, если отличаются источники полномочий.
3. Проверить отсутствие повторного эффекта и закрытие в исходной последовательности.

## Готово, когда

Есть таблица четырёх семей и одно решение для каждого варианта. Не изменены входные факты и обработка неизвестного намерения.

## Остановиться, если

Нужно смешать события разных владельцев или возникает общий изменяемый реестр.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.PhysicalIntentLifecycleCompositionTest' --tests '*.PhysicalIntentLifecycleArchitectureTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### D062 · INVESTIGATE

Согласовать трактовку позднего подтверждения, сохранив разные способы установления владельца.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierInfrastructureProcessModule.java:68 retirementFacts`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierStrategyProcessModule.java:81 retirementFacts`

### D063 · INVESTIGATE

Согласовать трактовку позднего подтверждения, сохранив разные способы установления владельца.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierPopulationProcessModule.java:131 retirementFacts`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierResourceSiteProcessModule.java:103 retirementFacts`

### D064 · INVESTIGATE

Согласовать трактовку позднего подтверждения, сохранив разные способы установления владельца.

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierPopulationProcessModule.java:168 lateDisposition`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierResourceSiteProcessModule.java:183 lateDisposition`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/FrontierStrategyProcessModule.java:111 lateDisposition`
