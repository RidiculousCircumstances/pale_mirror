# TEST-04 · Проверить 11 групп повторов в тестах

**Анализ** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск низкий · зависимость —.

В handoff/test-clones.tsv перечислены все реализации. Одинаковая подготовка не тождественна одинаковому утверждению.

## Исходники и проверки


## Порядок

Первый результат — проверяемое заключение. Шаги изменения кода ниже применимы только после положительного заключения и отдельного назначения реализации.

1. По одной группе хеша установить типы входа и проверяемый сбой в каждом тесте. Для конфигурации движка и persisted проверить разные журналы и разные операции восстановления.
2. Только одинаковые построители данных в одном пакете переносить в общий тестовый помощник. Ожидания и проверку результата оставить независимыми. Не менять production.
3. Запустить перечисленные классы одного модуля. Сохранить повтор, если слияние скрывает различия сценария.

## Готово, когда

По каждой группе принято отдельное решение, нет удаления уникальных проверок.

## Остановиться, если

Копия используется как независимый эталон или общий код вызовет зависимость на другую подсистему.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
git status --short
# Для конкретной пары модуля и теста см. приложение к задаче.
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### [test-clones](../handoff/test-clones.tsv)

Обрабатывать по одному файлу или одной группе с одинаковым хешем.
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceHiveDirectorTest.java` 57cdc935-aa48-321d-a74c-301a2b11a9c1 settlement 53
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceHiveDirectorTest'`
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionInteractionTest.java` 57cdc935-aa48-321d-a74c-301a2b11a9c1 settlement 85
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceInfectionInteractionTest'`
- `pale-mirror-domain/src/test/java/io/farfrontier/palemirror/frontier/reference/ReferenceInfectionLegacyTest.java` 57cdc935-aa48-321d-a74c-301a2b11a9c1 settlement 46
  - `./gradlew :pale-mirror-domain:test --tests 'io.farfrontier.palemirror.frontier.reference.ReferenceInfectionLegacyTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/InMemoryFrontierEngineTest.java` 5ac9df4e-8d18-32df-8abc-63394df91fae configuration 940
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.InMemoryFrontierEngineTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/ScheduledCalculationTest.java` 5ac9df4e-8d18-32df-8abc-63394df91fae configuration 174
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.ScheduledCalculationTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/InMemoryFrontierEngineTest.java` 365d2e93-ebc3-327a-a903-b7441107f400 reduce 956
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.InMemoryFrontierEngineTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/kernel/ScheduledCalculationTest.java` 365d2e93-ebc3-327a-a903-b7441107f400 reduce 190
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.kernel.ScheduledCalculationTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/DecontaminationProcessTest.java` 94de8a6d-aa22-3f80-b09f-f4a26c7d3c20 stateWithTask 158
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.DecontaminationProcessTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/SettlementServiceWorkProcessTest.java` 94de8a6d-aa22-3f80-b09f-f4a26c7d3c20 taskState 641
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.SettlementServiceWorkProcessTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/GuardMovementAdviceTest.java` 17b419ea-4177-3a88-8c1e-85f9318f6653 advance 55
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.GuardMovementAdviceTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ServiceExitMovementAdviceTest.java` 17b419ea-4177-3a88-8c1e-85f9318f6653 advanced 51
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ServiceExitMovementAdviceTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/HumanPopulationProcessTest.java` c41d051e-4c42-3218-b055-c4c6c9a68d2e command 373
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.HumanPopulationProcessTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/MedicalEvacuationOperationTest.java` c41d051e-4c42-3218-b055-c4c6c9a68d2e command 836
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.MedicalEvacuationOperationTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/HumanPopulationProcessTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 379
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.HumanPopulationProcessTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/HumanRoleAssignmentTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 163
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.HumanRoleAssignmentTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ResidentIdentityPresentationTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 41
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ResidentIdentityPresentationTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/SettlementSecurityTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 910
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.SettlementSecurityTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/navigation/LayeredPedestrianNavigationTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 233
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.navigation.LayeredPedestrianNavigationTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/persistence/CombatContactPressureTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 87
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.persistence.CombatContactPressureTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/persistence/CombatModuleTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 488
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.persistence.CombatModuleTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/persistence/CombatStylesTest.java` 0e08e171-a964-378b-96e9-935f8ccd824b combatProfile 104
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.persistence.CombatStylesTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ResourceStockColdRecoveryTest.java` 073ec313-0739-3dd0-a457-d62fef7ed11b persisted 121
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockColdRecoveryTest'`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ResourceStockRecoveryTest.java` 073ec313-0739-3dd0-a457-d62fef7ed11b persisted 48
  - `./gradlew :pale-mirror-frontier:test --tests 'io.farfrontier.palemirror.frontier.v3.model.ownership.ResourceStockRecoveryTest'`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentContainerMoveRecoveryTest.java` 1fb34eff-c25b-3b23-939d-8fe1e37621a1 persisted 14
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.ownership.EquipmentContainerMoveRecoveryTest'`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentGroundLossRecoveryTest.java` 1fb34eff-c25b-3b23-939d-8fe1e37621a1 persisted 24
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.ownership.EquipmentGroundLossRecoveryTest'`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentGroundPickupRecoveryTest.java` 1fb34eff-c25b-3b23-939d-8fe1e37621a1 persisted 14
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.ownership.EquipmentGroundPickupRecoveryTest'`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentContainerMoveRecoveryTest.java` 8b0b56d0-eb75-342e-b315-ac6fed4755b7 closed 29
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.ownership.EquipmentContainerMoveRecoveryTest'`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/StorageEgressRecoveryTest.java` 8b0b56d0-eb75-342e-b315-ac6fed4755b7 close 38
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.ownership.StorageEgressRecoveryTest'`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/EquipmentCreativePickupRecoveryTest.java` 37e9e491-d488-316c-be86-91a55f711936 persisted 13
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.ownership.EquipmentCreativePickupRecoveryTest'`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/ownership/StorageEgressRecoveryTest.java` 37e9e491-d488-316c-be86-91a55f711936 persist 26
  - `./gradlew :pale-mirror-neoforge:test --tests 'io.farfrontier.palemirror.internal.frontier.v3.ownership.StorageEgressRecoveryTest'`
