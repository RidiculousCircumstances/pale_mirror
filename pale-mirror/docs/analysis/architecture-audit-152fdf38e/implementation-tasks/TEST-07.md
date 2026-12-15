# TEST-07 — классифицировать оставшиеся проверки graybox projection

Добавлено при GEO-02; не изменяет исходные 59 карточек и матрицу аудита.

Расширенный FrontierGrayboxPlanTest: прежний тест 7 PASS / 12 FAIL,
кандидат этапа7 8 PASS / 11 FAIL. Единственное исправление — сильная проверка
разницы initial fabric и structural baseline по декларациям станков.
Оставшиеся падения воспроизводятся без этого изменения. Это не доказательство
правильности продукта и не основание автоматически удалять проверки.

Разобрать каждое обязательство на актуальной композиции: действительный дефект,
неполная подготовка либо недействующая предпосылка. Сохранить уникальные проверки
точного physical loss, состава проекции, доступа к станциям и восстановления.
Не возвращать старую population fixture и не менять архитектуру ради утверждений.

Перечень:
- `activeEngineeringWorksiteHasExactTemporaryFloorsAndTheirLossConflictsOnlyThatProject()`
- `everyBootstrapResidentUsesOneClearDeterministicStreetOrPerimeterSlot()`
- `everyDepotHasAVisibleWalkableServicePortRatherThanAnInteriorRemoteChestSocket()`
- `everyFixedBootstrapContainerHasOnePlannedProvenanceSupportSocketAndMobileHasNone()`
- `everyInfirmaryCompilesAnOpenTreatmentPortAndReachableBoundedCareFormation()`
- `freightEndpointsUseDeclaredExteriorStationsWithClearWideBodyFootprints()`
- `fullBootstrapCompilesAStableAttributablePlan()`
- `grownHiveGeometryIsACompleteSmallOverlayOverTheRetainedWorldBaseline()`
- `localObjectCellIndexMatchesTheFullPlanForEveryBuildingAndHiveOrgan()`
- `physicalLossIsAnExactDynamicMaskOverTheRetainedStructuralBaseline()`
- `structuralInputIgnoresActorMotionButInvalidatesOnSilhouetteChange()`

Evidence: build/architecture-audit/wave7-{base,candidate}-graybox.xml,
wave7-graybox-baseline-comparison.json. No new failing case in stage7.
