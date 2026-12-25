# API-01 · Разобрать публичные типы без входов из основного JAR

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Одиннадцать строк API-01. Точные имена из handoff/matrix.tsv важны из-за двух FrontierProjection.

## Исходники и проверки

- `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/ObservationPublisher.java`
- `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/SemanticLayer.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/TransportAnchor.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/world/FrontierRuntime.java`

## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Брать один тип из приложения к карточке. Проверить полное имя в Visuals, доступных зависимых JAR, META-INF, ресурсах, инструкциях pack и вызовах reflection.
2. Для FrontierProjection отличить api от frontier.v3.api. Для TransportAnchor проверить docs/frontier-v3-contract.md:470. Сопоставить старый формат и текущую опору.
3. Оставить публичный контракт при отсутствии данных о внешних потребителях. Подготовить отдельное решение по удалению только после установления границы поддержки.

## Готово, когда

Для каждого типа названа регистрация, конкретный потребитель, обязательство совместимости или причина сохранения до проверки.

## Остановиться, если

Внешний контракт неизвестен. Не удалять публичную поверхность автоматически.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
git status --short
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### Z001 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/ObservationPublisher.java · 7 строк`

### Z002 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/SemanticLayer.java · 11 строк`

### Z004 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceCoalitionProposal.java · 48 строк`

### Z005 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceCommitment.java · 40 строк`

### Z008 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceStrategicDirective.java · 21 строк`

### Z009 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceStrategicObjective.java · 52 строк`

### Z011 · INVESTIGATE

Два одноимённых типа api и frontier.v3.api. Публичный контракт проверять по полному имени

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/api/FrontierProjection.java · 10 строк`
- Упоминание `pale-mirror-api/src/main/java/io/farfrontier/palemirror/api/VisualProvider.java`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/DeferredTransactionPublicationTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.DeferredTransactionPublicationTest'`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/DeterminismFixture.java`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/InMemoryFrontierEngineTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.InMemoryFrontierEngineTest'`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/InMemoryFrontierReadinessTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.InMemoryFrontierReadinessTest'`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/ScheduledAdvisoryKernelTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisoryKernelTest'`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/ScheduledCalculationTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.ScheduledCalculationTest'`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/api/FrontierCanonicalStateAccess.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/api/FrontierEngine.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/kernel/FrontierEngineConfiguration.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/kernel/FrontierEngines.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/kernel/InMemoryFrontierEngine.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/kernel/ProjectionMapper.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/model/FrontierWorldProjection.java`
- Упоминание `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/world/FrontierProjectionMapper.java`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RuntimeCounterTestFixture.java`
- Упоминание `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/gametest/FrontierGrayboxGameTests.java`
- Упоминание `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/runtime/AuthoredVisualProvider.java`
- Упоминание `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/runtime/FrontierGrayboxBioformMaterialization.java`
- Упоминание `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/runtime/FrontierGrayboxCampaignMaterialization.java`
- Упоминание `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/runtime/FrontierGrayboxProjectionSupport.java`
- Упоминание `pale-mirror-visuals/src/main/java/io/farfrontier/palemirror/visuals/runtime/FrontierGrayboxRuntime.java`
- Упоминание `docs/frontier-v3-contract.md`
- Упоминание `docs/frontier-v3-implementation-plan.md`

### Z012 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/EngagementAttacker.java · 25 строк`

### Z019 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/HiveRelayCoverageProof.java · 21 строк`

### Z022 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/TransportAnchor.java · 40 строк`
- Упоминание `docs/archive/CONTINUITY_2026-09-05_engineer_handoff.md`
- Упоминание `docs/frontier-v3-architecture-audit.md`
- Упоминание `docs/frontier-v3-contract.md`
- Упоминание `docs/frontier-v3-implementation-plan.md`

### Z188 · INVESTIGATE

Публичный тип. Проверить поставляемые расширения и договор использования

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/world/FrontierRuntime.java · 130 строк`
