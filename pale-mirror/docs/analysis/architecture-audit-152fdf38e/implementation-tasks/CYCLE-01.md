# CYCLE-01 · Убрать обратную ссылку спроса на оптимизатор

**Локально** · [правила передачи](../10-transfer.md) · база 152fdf38e · риск средний · зависимость —.

S1619 содержит прямую пару HouseholdFoodDemand:22 → OwnedProductionDemand.supports:2008 и обратные чтения спроса на 1448,1581,1614,1642,1738.

## Исходники и проверки

- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/OwnedProductionDemand.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/HouseholdFoodDemand.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/HouseholdFoodBuffer.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/ProductionMaterialContinuation.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ownership/StationSupplyPlanning.java`
- `pale-mirror-frontier/src/main/java/io/farfrontier/palemirror/frontier/v3/model/ProductionCatalog.java`
- `pale-mirror-neoforge/src/main/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedProductionAllocation.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/HouseholdFoodDemandTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ProductionStationRecipeTest.java`
- `pale-mirror-frontier/src/test/java/io/farfrontier/palemirror/frontier/v3/model/ownership/OwnedProductionDemandTest.java`
- `pale-mirror-neoforge/src/test/java/io/farfrontier/palemirror/internal/frontier/v3/FrontierV3OwnedCropDemandTest.java`

## Порядок

1. Сверить все потребители supports. Перенести проверку совместимости станции, оборудования и рецепта к ProductionCatalog, если отсутствует эквивалент.
2. Сохранить порядок requireEquipment, capability и прочих ограничений. Перевести внутренние обращения. При неизвестных внешних потребителях сохранить делегирующий public supports.
3. Сравнить число обслуживаемых пекарен, несовместимую станцию, оборудование без допуска, дубли и активный заказ.

## Готово, когда

У HouseholdFoodDemand нет ссылки на OwnedProductionDemand. Изменение размера всей S1619 не является условием. Потребление и разрешения прежние.

## Остановиться, если

Это требует обратной зависимости каталога на исполнение или меняет публичный контракт.

## Проверка после согласованного изменения

Команды выполняются из каталога реализации. Для исследования без изменения кода достаточно приложить воспроизводимое наблюдение. Новые сценарии добавлять в перечисленные классы либо явно дополнять фильтр.

```bash
git diff --check
./gradlew :pale-mirror-frontier:test --tests '*.HouseholdFoodDemandTest' --tests '*.ProductionStationRecipeTest' --tests '*.OwnedProductionDemandTest'
./gradlew :pale-mirror-neoforge:test --tests '*.FrontierV3OwnedCropDemandTest'
```

Перед изменением сверить текущие вызывающие места и контракты с базой. В результате указать изменённые символы, наблюдаемое поведение, реальные проверки и оставшийся риск. Не менять мир, схему или публичный формат в рамках карточки.

## Основания и точные пути

### S1619 · INVESTIGATE

Модель и процессы frontier. Отделить чтение состояния от принятия решения по конкретному обратному ребру, не дробить все типы.

- `ContainerSocketSupport → GrayboxCell → GrayboxSemanticPart → FrontierWireTags → DefenderEquipmentReturnVisit → ResourceStorageAccess → FrontierWorldState → ActorExecutionComposition → ClinicalActivityCapability → ClinicalCareProcess → ResidentActivityProcess → StrategicObjectiveProcess → MedicalTreatmentProcess → FrontierWorldProcessCatalog → ExtractionWorkProcessModule → ExtractionGeometryChanged → ExtractionWorksiteBlocks → ContainerSocketSupport`
