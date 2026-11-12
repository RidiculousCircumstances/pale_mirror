package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.buildings.AuthoredStoragePlan;

import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;

import io.farfrontier.palemirror.frontier.v3.api.FixedRatio;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Fresh-world assembly kept outside the mutable-state aggregate. */
final class FrontierWorldInitialState {
    private FrontierWorldInitialState() { }

    static FrontierWorldState create(FrontierBootstrap bootstrap,io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState sources) {
        java.util.Objects.requireNonNull(sources);
        if(sources.treeDirectory().isEmpty() && sources.work().isEmpty() && sources.nextWorkOrdinal()==1) return create(bootstrap);
        if(bootstrap.ruleset().forestry().source()!=io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.Source.NATIVE_TREES
                || !sources.work().isEmpty() || sources.nextWorkOrdinal()!=1)
            throw new IllegalArgumentException("initial native forest cannot contain work or an authored source");
        for(var region:sources.regions().values())for(var tree:region.values())
            if(!tree.equals(io.farfrontier.palemirror.frontier.v3.model.forestry.ForestTree.initial(tree.declaration())))
                throw new IllegalArgumentException("initial native forest contains source aftermath");
        return create(bootstrap).withChanges(FrontierWorldStateUpdate.begin().forest(sources));
    }
    static FrontierWorldState create(FrontierBootstrap bootstrap) {
        Map<SubjectId, ActorLocation> actors = new LinkedHashMap<>(); HumanPopulation population = HumanPopulation.bootstrap(bootstrap);
        bootstrap.settlements().forEach(settlement -> bootstrap.legacyResidents(settlement).forEach(resident ->
                actors.put(resident.id(), ActorLocation.standingOn(new SurfaceAnchor(resident.home()), ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER))));
        HiveColony colony = HiveColony.empty().withBioformLifecycles(initialBioformLifecycles(bootstrap));
        bootstrap.hive().bioforms().forEach(bioform -> {
            BioformLifecycle lifecycle = colony.bioformLifecycles().get(bioform.id());
            if (lifecycle.phase().occupiesCocoon()) {
                HiveCocoonSlot slot = lifecycle.homeSlot().orElseThrow();
                actors.put(bioform.id(), ActorLocation.standingOn(new SurfaceAnchor(HiveCocoonPlan.cocoonCell(organ(bootstrap, slot.hibernaculumId()), slot)), ActorKind.BIOFORM, UnitNavigationProfile.ZOMBIE));
            } else {
                actors.put(bioform.id(), ActorLocation.standingOn(new SurfaceAnchor(bioform.position()), ActorKind.BIOFORM, UnitNavigationProfile.ZOMBIE));
            }
        });
        var fleet = TransportFleetBootstrap.initial(bootstrap);
        fleet.assets().values().forEach(asset -> actors.put(asset.actorId(),
                ActorLocation.standingOn(asset.homeStation(), ActorKind.PACK_ANIMAL, UnitNavigationProfile.DONKEY)));
        Map<SubjectId, StructureCondition> structures = new LinkedHashMap<>();
        bootstrap.settlements().forEach(settlement -> settlement.structures().forEach(structure -> structures.put(structure.id(), StructureCondition.INTACT)));
        Map<SubjectId, ContainerRecord> containers = new LinkedHashMap<>();
        var installation = GrayboxQuarryPlan.compile(bootstrap);
        var extraction = installation.sites();
        extraction.deposits().values().forEach(deposit -> containers.put(installation.initialContainers().get(deposit.site().id()),
                new ContainerRecord(installation.initialContainers().get(deposit.site().id()), deposit.site().settlementId(), 27, ContainerPurpose.EXTRACTIVE_STORAGE)
                        .withStorage(new ResourceStoragePolicy(new ShipmentEndpoint.ExtractiveSite(deposit.site().settlementId(),
                                deposit.site().id(), installation.initialContainers().get(deposit.site().id()), deposit.site().layout().storagePort()),
                                new ResourceStorageFilter(false, bootstrap.ruleset().tools().definitions().keySet(),
                                        Map.of("pale_mirror:extracted_materials", bootstrap.ruleset().extraction().definitions().stream().flatMap(definition -> definition.coldOutput().stream())
                                                .map(output -> output.itemKind()).collect(java.util.stream.Collectors.toSet()))), 0, ResourceStorageRole.LOCAL_BUFFER))));
        bootstrap.settlements().forEach(settlement -> {
            if (settlement.structures().stream().filter(b -> b.kind() == StructureKind.DEPOT)
                    .anyMatch(AuthoredStoragePlan::authored)) return;
            SubjectId id = FrontierWorldState.depotId(settlement.id());
            containers.put(id, new ContainerRecord(id, settlement.id(), 27, ContainerPurpose.SETTLEMENT_DEPOT)
                    .withStorage(new ResourceStoragePolicy(GoodsParticipantDeclarations.endpoint(settlement), CommunalDiningPlan.generalFilter(bootstrap), 0, ResourceStorageRole.WAREHOUSE)));
        });
        bootstrap.settlements().forEach(settlement -> settlement.structures().stream()
                .filter(structure -> ProductionFacilityLayout.supports(structure.kind())).forEach(workshop -> {
                    for (ProductionStationSpec station : ProductionFacilityLayout.stations(workshop)) {
                    containers.put(station.containerId(), new ContainerRecord(station.containerId(), settlement.id(), station.inventorySize(), ContainerPurpose.PRODUCTION_STATION,
                            java.util.Optional.of(station)));
                    }
                    if (workshop.kind() == StructureKind.SMELTERY && !AuthoredStoragePlan.authored(workshop)) {
                        var storage = ProductionFacilityLayout.metalStorage(workshop); containers.put(storage.id(), storage);
                    }
                }));
        bootstrap.hive().organs().forEach(organ -> organ.containerId().ifPresent(container -> containers.put(container, new ContainerRecord(container, bootstrap.hive().id(), 27, ContainerPurpose.HIVE_STORE))));
        if (bootstrap.settlements().stream().flatMap(home -> home.structures().stream()).noneMatch(AuthoredStoragePlan::authored))
            containers.put(FrontierRouteNetwork.MAINTENANCE_CONTAINER, new ContainerRecord(FrontierRouteNetwork.MAINTENANCE_CONTAINER, FrontierRouteNetwork.OWNER, 27, ContainerPurpose.ROUTE_MAINTENANCE));
        fleet.assets().values().forEach(asset -> containers.put(asset.containerId(),
                new ContainerRecord(asset.containerId(), asset.homeSettlementId(), asset.stackSlots(), ContainerPurpose.MOBILE_STORAGE)));
        var fieldBuffers=GrayboxFieldStoragePlan.compile(bootstrap);
        fieldBuffers.forEach(buffer->containers.put(buffer.container().id(),buffer.container()));
        var authored = AuthoredStoragePlan.compile(bootstrap);
        authored.forEach(entry -> containers.put(entry.container().id(), entry.container()));
        var pantries = CommunalDiningPlan.compile(bootstrap);
        pantries.forEach(pantry -> containers.put(pantry.container().id(), pantry.container()));
        var surfaces = new LinkedHashMap<>(ContainerSurfaceManifest.initial(bootstrap));
        authored.forEach(entry -> surfaces.put(entry.surface().containerId(), entry.surface()));
        pantries.forEach(pantry -> surfaces.put(pantry.surface().containerId(), pantry.surface()));
        fieldBuffers.forEach(buffer->surfaces.put(buffer.surface().containerId(),buffer.surface()));
        extraction.deposits().values().forEach(deposit -> surfaces.put(installation.initialContainers().get(deposit.site().id()),
                new ContainerSurface(installation.initialContainers().get(deposit.site().id()), deposit.site().layout().container(), ContainerSurfaceStatus.UNMATERIALIZED)));
        fleet.assets().values().forEach(asset -> surfaces.put(asset.containerId(),
                new ContainerSurface(asset.containerId(), new ContainerLocation.Mobile(asset.actorId()),
                        ContainerSurfaceStatus.UNMATERIALIZED)));
        SubjectId firstDepot = FrontierWorldState.depotId(bootstrap.settlements().getFirst().id()); Map<SubjectId, ExactItemStack> items = new LinkedHashMap<>();
        for (var deposit : extraction.deposits().values()) {
            var site = deposit.site();
            int slot = 0;
            var equipment = GrayboxToolCatalog.initialFor(bootstrap.ruleset().tools(),
                    site.layout().cells().stream().map(cell -> cell.definition().toolRequirement()).toList());
            for (var definition : equipment) for (int worker = 0; worker < bootstrap.ruleset().extraction().minersPerSite(); worker++) {
                SubjectId tool = new SubjectId("item:quarry-tool-" + java.util.UUID.nameUUIDFromBytes(
                        (site.id().value() + "|" + slot).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                items.put(tool, new ExactItemStack(tool, site.settlementId(), definition.itemKind(), 1,
                        new InventoryCustody.ContainerSlot(installation.initialContainers().get(site.id()), slot), definition.pristine()));
                slot++;
            }
        }
        FungibleResourceLedger resources = FungibleResourceLedger.empty();
        if (bootstrap.ruleset().genesis().worksites()
                == io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.Worksites.AUTHORED_GRAYBOX) {
            SubjectId wheat = new SubjectId("lot:bootstrap-1-wheat");
            resources = resources.issue(new ResourceLot(wheat, bootstrap.settlements().getFirst().id(), "minecraft:wheat", 64,
                    "bootstrap", List.of()), new CustodyAccount(new SubjectId("custody:container-1-depot"), new ResourceCustody.Container(firstDepot), Map.of(wheat, 64), Map.of()));
            // Settlement one demonstrates the wheat-to-bread production vertical. Every other
            // graybox settlement needs an explicit, finite starter food lot: its first field
            // matures during FREE, and at the next WORK boundary the new personal hunger rule
            // would otherwise block the very first harvest with no local bread source.
            for (Settlement settlement : bootstrap.settlements().subList(1, bootstrap.settlements().size())) {
                String suffix = settlement.id().value().substring("settlement:".length());
                SubjectId bread = new SubjectId("lot:bootstrap-" + suffix + "-bread");
                SubjectId depot = FrontierWorldState.depotId(settlement.id());
                resources = resources.issue(new ResourceLot(bread, settlement.id(), "minecraft:bread", 64,
                        "bootstrap-starter-food", List.of()), new CustodyAccount(
                        ReferenceContainerCustody.scopeId(CommunalDiningPlan.initialFoodStorage(bootstrap, settlement.id())),
                        new ResourceCustody.Container(CommunalDiningPlan.initialFoodStorage(bootstrap, settlement.id())), Map.of(bread, 64), Map.of()));
            }
        }
        bootstrap.settlements().forEach(settlement -> {
            SubjectId depot = FrontierWorldState.depotId(settlement.id());
            var equipment = GrayboxToolCatalog.initialFor(bootstrap.ruleset().tools(), bootstrap.ruleset().fields().crops().stream().map(policy -> policy.kind().crop().harvestTool()).distinct().toList());
            int nextSlot = 0;
            for (var definition : equipment) for (int worker = 0;
                    worker < bootstrap.ruleset().labour().entries().get(ResidentWorkKind.AGRICULTURE).targetWorkers()
                            && nextSlot < containers.get(depot).slotCount(); worker++) {
                var id = new SubjectId("item:bootstrap-field-tool-" + settlement.id().value().replace(':', '-') + "-" + nextSlot);
                items.put(id, new ExactItemStack(id, settlement.id(), definition.itemKind(), 1,
                        new InventoryCustody.ContainerSlot(depot, nextSlot++), definition.pristine()));
            }
        });
        // Explicit minimal bootstrap for the accepted wood/handle cycle. Other equipment uses its existing genesis declaration.
        if (bootstrap.ruleset().forestry().starterEquipment().isPresent()) for (var home : bootstrap.settlements()) {
            if (bootstrap.ruleset().forestry().source()!=io.farfrontier.palemirror.frontier.v3.model.forestry.ForestryRules.Source.NATIVE_TREES
                    && bootstrap.ruleset().forestry().patches().stream().noneMatch(patch -> patch.knownBy().equals(home.id()))) continue;
            var grant = bootstrap.ruleset().forestry().starterEquipment().orElseThrow();
            var definition = bootstrap.ruleset().tools().require(grant.itemKind());
            var depot = FrontierWorldState.depotId(home.id());
            for (int worker = 0; worker < grant.quantity(); worker++) {
                int slot = 0;
                while (true) {
                    var address = new InventoryCustody.ContainerSlot(depot, slot);
                    if (items.values().stream().noneMatch(item -> item.custody().equals(address))) break;
                    slot++;
                }
                var id = new SubjectId("item:bootstrap-forestry-axe-" + home.id().value().replace(':', '-') + "-" + worker);
                items.put(id, new ExactItemStack(id, home.id(), definition.itemKind(), 1,
                        new InventoryCustody.ContainerSlot(depot, slot), definition.pristine()));
            }
        }
        // Finite pioneer equipment, as in authored mining genesis. No source, stock or worker is granted here.
        bootstrap.ruleset().extraction().nativeSources().ifPresent(policy -> {
            for (var home : bootstrap.settlements()) {
                var depot = containers.get(FrontierWorldState.depotId(home.id()));
                int ordinal = 0;
                for (var grant : policy.starterTools()) {
                    var definition = bootstrap.ruleset().tools().require(grant.itemKind());
                    for (int count = 0; count < grant.quantity(); count++) {
                        int slot = 0;
                        while (slot < depot.slotCount()) {
                            var address = new InventoryCustody.ContainerSlot(depot.id(), slot);
                            if (items.values().stream().noneMatch(item -> item.custody().equals(address))) break;
                            slot++;
                        }
                        if (slot == depot.slotCount()) throw new IllegalArgumentException("initial mineral equipment exceeds depot capacity");
                        var id = new SubjectId("item:bootstrap-native-mineral-" + home.id().value().replace(':', '-') + "-" + ordinal++);
                        items.put(id, new ExactItemStack(id, home.id(), definition.itemKind(), 1,
                                new InventoryCustody.ContainerSlot(depot.id(), slot), definition.pristine()));
                    }
                }
            }
        });
        int stockIndex = 0;
        for (var stock : bootstrap.ruleset().initialSettlementStocks().stream()
                .sorted(java.util.Comparator.comparing(InitialSettlementStock::canonicalText)).toList()) {
            var settlement = FrontierWorldStateSupport.settlement(bootstrap, stock.settlementId());
            SubjectId depot = bootstrap.ruleset().residentLife().foods().find(stock.itemKind()).isPresent()
                    ? CommunalDiningPlan.initialFoodStorage(bootstrap, settlement.id()) : FrontierWorldState.depotId(settlement.id());
            SubjectId lot = new SubjectId("lot:initial-public-stock-" + ++stockIndex);
            SubjectId staging = new SubjectId("custody:initial-public-stock-" + stockIndex);
            resources = resources.issue(new ResourceLot(lot, settlement.id(), stock.itemKind(), stock.quantity(),
                    "bootstrap-initial-public-stock", List.of()), new CustodyAccount(staging,
                    new ResourceCustody.Container(depot), Map.of(lot, stock.quantity()), Map.of()));
            var target = ReferenceContainerCustody.scopeId(depot);
            resources = resources.accounts().containsKey(target)
                    ? resources.transfer(staging, target, Map.of(lot, stock.quantity()), Map.of())
                    : resources.transferToNewAccount(staging, new CustodyAccount(target,
                            new ResourceCustody.Container(depot), Map.of(lot, stock.quantity()), Map.of()));
        }
        SubjectId biomass = new SubjectId("lot:bootstrap-hive-biomass"); SubjectId eastStore = new SubjectId("container:hive-east-store");
        resources = resources.issue(new ResourceLot(biomass, bootstrap.hive().id(), "minecraft:rotten_flesh", 64, "bootstrap", List.of()),
                new CustodyAccount(new SubjectId("custody:container-hive-east-store"), new ResourceCustody.Container(eastStore), Map.of(biomass, 64), Map.of()));
        Map<InfectionCell, FixedRatio> infection = new LinkedHashMap<>();
        bootstrap.hive().seedNests().forEach(nest -> seedInfection(infection, InfectionCell.at(nest.anchor())));
        return new FrontierWorldState(bootstrap, actors, structures, infection, new ExactInventory(containers, items, Map.of(), Map.of(), Map.of(), Map.of(),
                surfaces, EconomicLedger.bootstrap(bootstrap),
                        resources), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), colony, Map.of(), Map.of(), Map.of(),
                        Map.of(), Map.of(), RouteTopology.initial(), StrategicPlanState.initial(bootstrap), population,
                        CompanyRegistry.empty().withGoodsTrade(GoodsTradeState.empty().withParticipants(GoodsParticipantDeclarations.initial(bootstrap))),
                        ResourceSiteState.initial(bootstrap), PhysicalReplicaCustodyState.empty(),
                        DeferredAftermathState.empty(), FencedRecoveryState.empty(), DiagnosticIncidentIndex.empty(),
                        Map.of(), io.farfrontier.palemirror.frontier.v3.model.execution.ActorExecutionState.empty(),
                        ShipmentState.empty(), io.farfrontier.palemirror.frontier.v3.model.group.UnitGroupState.empty(), fleet, extraction,
                        new ProductionStations(containers.values().stream().flatMap(container -> container.productionStation().stream())
                                .collect(java.util.stream.Collectors.toMap(ProductionStationSpec::id,
                                        station -> ProductionStations.Machine.installed(station.id())))));
    }

    private static Map<SubjectId, BioformLifecycle> initialBioformLifecycles(FrontierBootstrap bootstrap) {
        Map<SubjectId, BioformLifecycle> lifecycles = new LinkedHashMap<>();
        for (HiveNest nest : bootstrap.hive().seedNests()) {
            List<HiveOrgan> hibernacula = bootstrap.hive().organs().stream()
                    .filter(organ -> organ.nestId().equals(nest.id()) && organ.kind() == HiveOrganKind.HIBERNACULUM)
                    .sorted(java.util.Comparator.comparing(HiveOrgan::id)).toList();
            int slotOrdinal = 0;
            for (Bioform bioform : bootstrap.hive().bioforms().stream().filter(value -> value.nestId().equals(nest.id())).sorted(java.util.Comparator.comparing(Bioform::id)).toList()) {
                HiveCocoonSlot slot = new HiveCocoonSlot(hibernacula.get(slotOrdinal / HiveCocoonSlot.MAX_SLOTS_PER_HIBERNACULUM).id(),
                        slotOrdinal % HiveCocoonSlot.MAX_SLOTS_PER_HIBERNACULUM);
                lifecycles.put(bioform.id(), HivePhysiologySupport.initiallyDeployed(bootstrap.hive(), bioform)
                        ? BioformLifecycle.active(slot) : BioformLifecycle.dormant(slot));
                slotOrdinal++;
            }
        }
        return Map.copyOf(lifecycles);
    }

    private static HiveOrgan organ(FrontierBootstrap bootstrap, SubjectId organId) {
        return bootstrap.hive().organs().stream().filter(organ -> organ.id().equals(organId)).findFirst()
                .orElseThrow(() -> new IllegalStateException("bootstrap cocoon references an absent HIBERNACULUM"));
    }

    /**
     * A seed nest begins as an actual local infection territory, not as one roof-sized marker.
     *
     * <p>Every member is still one exact four-by-four canonical cell. The nine-cell cluster
     * gives a player a readable twelve-by-twelve alien surface from the first natural visit,
     * while retaining meaningful growth: the hive's ordinary expansion task can only advance
     * from the cluster's outer cells. The centre/pulse/palisade values are simulation state,
     * not presentation-only colour choices.</p>
     */
    private static void seedInfection(Map<InfectionCell, FixedRatio> infection, InfectionCell centre) {
        for (int localX = -1; localX <= 1; localX++) for (int localZ = -1; localZ <= 1; localZ++) {
            long intensity = localX == 0 && localZ == 0 ? 750_000L
                    : localX == 0 || localZ == 0 ? 500_000L : 250_000L;
            InfectionCell cell = new InfectionCell(Math.addExact(centre.x(), localX), Math.addExact(centre.z(), localZ));
            if (infection.put(cell, new FixedRatio(new FixedScalar(intensity))) != null) {
                throw new IllegalArgumentException("overlapping hive seed infection cells");
            }
        }
    }
}
