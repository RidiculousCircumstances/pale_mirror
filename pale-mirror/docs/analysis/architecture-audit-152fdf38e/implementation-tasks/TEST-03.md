# TEST-03 · Проверить 44 типа с упоминаниями за пределами main

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

Имена и конкретные Java-потребители в handoff/type-evidence.tsv. Упоминание может быть строкой или комментарием.

## Исходники и проверки


## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. Выбрать один Z-ID из приложения, разрешить полное имя и область использования. Исключить внешние контракты, пилот, поставляемые дополнения и обращения через конфигурацию.
2. Для каждого теста назвать рабочий путь с тем же обязательством. Утилиту, используемую исключительно как фикстура, переносить в test только при одном модуле, в testFixtures при реальном общем потребителе. Не переносить обязанность production в тестовый код.
3. Скомпилировать оба затронутых набора и выполнить конкретный тест из списка потребителей фильтром --tests по его полному имени.

## Готово, когда

По каждому ID есть свидетельство использования либо основание оставить или перенести. Тест проверяет актуальный код и его отрицательный сценарий.

## Остановиться, если

Тип публичен, используется внешним поставщиком, упомянут только в старой проверке или отсутствует доказательство замены. Зафиксировать и оставить.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
git status --short
# Для конкретной пары модуля и теста см. приложение к задаче.
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### Z003 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceCanonicalStateConformance.java · 61 строк`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceCanonicalStateFullTest.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceCanonicalStateFullTest'`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceCanonicalStateMultiSeedTest.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceCanonicalStateMultiSeedTest'`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceCanonicalStateV2Test.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceCanonicalStateV2Test'`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceGrayboxCanonicalStateTest.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceGrayboxCanonicalStateTest'`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceSimulationEngineTest.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceSimulationEngineTest'`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceSourceFixtureConformanceTest.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceSourceFixtureConformanceTest'`

### Z006 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceGrayboxCalibration.java · 144 строк`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceGrayboxCalibrationTest.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceGrayboxCalibrationTest'`

### Z007 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-domain/src/main/java/io/farfrontier/palemirror/frontier/reference/ReferenceIntelRecord.java · 44 строк`
- Упоминание `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceOperationManagerTest.java`
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceOperationManagerTest'`

### Z010 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/api/FrontierAdvisoryStatus.java · 10 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/ScheduledAdvisoryKernelTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisoryKernelTest'`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/api/FrontierCanonicalStateAccess.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/kernel/InMemoryFrontierEngine.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/kernel/ScheduleExecutionIndex.java`
- Упоминание `pale-mirror-frontier/src/testFixtures/java/io/farfrontier/palemirror/frontier/v3/kernel/ScheduledActionQueue.java`

### Z013 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ExtractionTerraceView.java · 35 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ExtractionTerracesTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ExtractionTerracesTest'`

### Z014 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierContainerSocketPlan.java · 121 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ExtractionSourceCustodyTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ExtractionSourceCustodyTest'`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/FrontierGrayboxPlanTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.FrontierGrayboxPlanTest'`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ProductionStationSpecTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ProductionStationSpecTest'`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ResourceStorageTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ResourceStorageTest'`

### Z016 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierInfectionOverlayPlan.java · 40 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/FrontierWorldStateTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateTest'`

### Z017 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FrontierSettlementWorkDiagnostic.java · 102 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/StrategicObjectiveProcessTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.StrategicObjectiveProcessTest'`
- Упоминание `tools/engineering/frontier_v3_architecture_debt.yml`

### Z018 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/FungibleProductionLayout.java · 69 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/FungibleProductionLifecycleTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.FungibleProductionLifecycleTest'`

### Z020 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/KnownNavigationBlocks.java · 15 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ExtractionTerrainFactsTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ExtractionTerrainFactsTest'`

### Z021 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ObservedTraversalCursor.java · 29 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/TraversalPathTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.TraversalPathTest'`

### Z023 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/combat/CombatStatus.java · 35 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/SettlementSecurityTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.SettlementSecurityTest'`
- Упоминание `docs/frontier-v3-combat-module-plan.md`

### Z024 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/combat/MeleeApproach.java · 28 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/GuardProgressAdviceTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.GuardProgressAdviceTest'`

### Z025 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianSpatialIndex.java · 51 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/PedestrianSpatialIndexTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianSpatialIndexTest'`

### Z026 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/CombatManeuverPreparation.java · 146 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/GuardProgressAdviceTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.GuardProgressAdviceTest'`

### Z027 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/process/ProductionStationProgressObligation.java · 38 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ProductionStationLifecycleTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ProductionStationLifecycleTest'`

### Z028 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/worldgen/NaturalSettlementConnectivity.java · 25 строк`
- Упоминание `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/NaturalFirstFieldTest.java`
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.NaturalFirstFieldTest'`
- Упоминание `docs/checkpoint-natural-twelve-cut-20261119.md`

### Z063 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyFacts.java · 71 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EconomyProjectionTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EconomyProjectionTest'`
- Упоминание `docs/market-analytics-r229.md`

### Z064 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EnvironmentalAdmission.java · 44 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3EnvironmentalAdmissionTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3EnvironmentalAdmissionTest'`

### Z070 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GoalAlternatives.java · 41 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3GoalAlternativesTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3GoalAlternativesTest'`

### Z074 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3HarvestRetainedHandEvidence.java · 47 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3HarvestRetainedHandEvidenceTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3HarvestRetainedHandEvidenceTest'`

### Z075 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3HarvestSceneReleaseBarrier.java · 37 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3HarvestSceneReleaseBarrierTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3HarvestSceneReleaseBarrierTest'`

### Z076 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3HopperCarrierLedger.java · 67 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalStoresTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PhysicalStoresTest'`

### Z079 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3IndexedProbeCursor.java · 33 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3IndexedProbeCursorTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3IndexedProbeCursorTest'`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PendingProjectionTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PendingProjectionTest'`

### Z080 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3InfectionOverlayLedger.java · 215 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalStoresTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PhysicalStoresTest'`

### Z090 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ObjectBoardCard.java · 57 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ObjectBoardCardTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ObjectBoardCardTest'`

### Z093 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalIntentScheduling.java · 33 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalIntentSchedulingTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PhysicalIntentSchedulingTest'`
- Упоминание `docs/frontier-v3-architecture-audit.md`

### Z094 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalLanes.java · 42 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalLanesTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PhysicalLanesTest'`

### Z095 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalObservationLedger.java · 173 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalStoresTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PhysicalStoresTest'`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/PhysicalDeltaSemanticIdentityArchitectureTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.PhysicalDeltaSemanticIdentityArchitectureTest'`

### Z099 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PreLeaseDemandGate.java · 14 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteHarvestSceneExecutorTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ResourceSiteHarvestSceneExecutorTest'`

### Z100 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PreparationAdmission.java · 39 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PhysicalPassTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PhysicalPassTest'`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PreparationAdmissionTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PreparationAdmissionTest'`
- Упоминание `docs/first-visit-loading-r221.md`

### Z101 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PreparationWindow.java · 47 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3PreparationWindowTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3PreparationWindowTest'`

### Z102 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ProjectionWriteBudget.java · 58 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ProjectionWriteBudgetTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ProjectionWriteBudgetTest'`

### Z105 · RETAIN

Вызов из src/pilot/FrontierV3OperationStorageGameTests.java:35. Сохранить key(owner,step)

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResidentMealNativeOperation.java · 41 строк`
- Упоминание `pale-mirror-neoforge/src/pilot/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OperationStorageGameTests.java`

### Z107 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceFieldProjectionSelection.java · 40 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceFieldProjectionSelectionTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ResourceFieldProjectionSelectionTest'`

### Z108 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteHarvestReleaseBinding.java · 28 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteHarvestSceneExecutorTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ResourceSiteHarvestSceneExecutorTest'`

### Z109 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RetiredOperationRanges.java · 48 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3RetiredOperationRangesTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3RetiredOperationRangesTest'`

### Z113 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SceneStrikeReceipt.java · 81 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3SceneStrikeReceiptTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3SceneStrikeReceiptTest'`

### Z119 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TownTradeCards.java · 132 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TownTradeCardsTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3TownTradeCardsTest'`

### Z120 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TraversalEdgeEnvelope.java · 17 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteHarvestSceneExecutorTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ResourceSiteHarvestSceneExecutorTest'`

### Z121 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TraversalFoundryAudit.java · 348 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TraversalFoundryAuditTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3TraversalFoundryAuditTest'`
- Упоминание `docs/archive/CONTINUITY_2026-09-05_engineer_handoff.md`

### Z122 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3TraversalScheduleGate.java · 53 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3ResourceSiteHarvestSceneExecutorTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3ResourceSiteHarvestSceneExecutorTest'`

### Z125 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteEvidence.java · 42 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteWitnessTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3WorksiteWitnessTest'`

### Z126 · INVESTIGATE

Есть потребитель вне серверного main. Проверить, тестируется ли реальная ветка, при необходимости перенести чистую фикстуру

- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteWrites.java · 16 строк`
- Упоминание `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3WorksiteWitnessTest.java`
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.FrontierV3WorksiteWitnessTest'`
