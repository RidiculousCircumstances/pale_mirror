package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.supply.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Authored single-home workshop. Legacy quarry controls use the tiny bootstrap.
 * The plain scenario uses a single surveyed ruleset for population, field and production. */
final class WorkshopMap {
    final FrontierRuleset rules = FrontierRulesets.installed("frontier-v3-natural-twelve-r43");
    final FrontierBootstrap world;
    final int fieldCells;
    final Optional<CultivationOwnerState> openingField;
    final Optional<ForestryOwnerState> grove;
    final boolean emptyGranary;
    final Settlement town;
    final SubjectId home;
    final SurfaceAnchor floor;
    final WorldRegistration registration;
    final List<ResidentProfile> living;
    final SettlementActivityState activity;
    final SettlementEconomyState economy;
    final ExtractionOwnerState mine;
    final SubjectId warehouse;
    final List<ContainerRecord> stores;
    final List<ProductionStationOwnerState> stations;
    final CanonicalOwnerId dispatch;
    final CanonicalOwnerId cultivation;
    final List<ExactEquipmentState> tools;
    final ResourceStockState stock;
    final List<ResourceStockGenesis.Source> ports;

    WorkshopMap(int stone, boolean serviceable) {
        this(stone, serviceable, true);
    }

    WorkshopMap(int stone, boolean serviceable, boolean equipped) {
        this(FrontierBootstrapper.create(new WorldId("offline:workshop"), 140), stone, serviceable, equipped, false, 1, false, false);
    }
    WorkshopMap(FrontierBootstrap initial, int stone, boolean serviceable, boolean equipped, boolean emptyGranary, int fieldCells, boolean timber, boolean carpentry) {
        this(initial, stone, serviceable, equipped, emptyGranary, fieldCells, timber, carpentry, 0);
    }

    WorkshopMap(FrontierBootstrap initial, int stone, boolean serviceable, boolean equipped, boolean emptyGranary,
            int fieldCells, boolean timber, boolean carpentry, int settlement) {
        this(initial, stone, serviceable, equipped, emptyGranary, fieldCells, timber, carpentry, settlement, QuarryLayout.SINGLE);
    }

    enum QuarryLayout { SINGLE, SHARED_PICK, SEPARATE_PICKS }

    static WorkshopMap pairedQuarries(QuarryLayout layout) {
        return new WorkshopMap(FrontierBootstrapper.create(new WorldId("offline:workshop"), 140),
                0, false, true, false, 1, false, false, 0, layout);
    }

    private WorkshopMap(FrontierBootstrap initial, int stone, boolean serviceable, boolean equipped, boolean emptyGranary,
            int fieldCells, boolean timber, boolean carpentry, int settlement, QuarryLayout layout) {
        this.fieldCells = fieldCells;
        world = initial;
        this.emptyGranary = emptyGranary;
        town = world.settlements().get(settlement);
        home = town.id();
        floor = new SurfaceAnchor(town.anchor());
        registration = new WorldRegistration(owner(CanonicalOwnerId.Kind.WORLD_REGISTRATION,
                new SubjectId("world:workshop")), new UUID(0, 1), world.seed(), world.canonicalSha256());
        var population = OwnedActorDeclaration.of(world);
        living = town.residents().stream().limit(6)
                .map(resident -> population.get(resident.id()).profile().orElseThrow()).toList();
        activity = SettlementActivityState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home),
                living.stream().map(ResidentProfile::id).toList(), rules.residentLife());
        economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home),
                ResidentWorkPermissions.none());
        var sources = new TreeMap<SubjectId, ExtractionOwnerState.Source>();
        var first = quarry("quarry", 0);
        sources.put(first.deposit().site().id(), first);
        if (layout != QuarryLayout.SINGLE) {
            var second = quarry("east", 7);
            sources.put(second.deposit().site().id(), second);
        }
        mine = new ExtractionOwnerState(owner(CanonicalOwnerId.Kind.EXTRACTION, home), 0, sources,
                Optional.empty(), 0, 0, Map.of());
        openingField = timber ? Optional.of(FieldVisit.plot(this, floor.offset(8, 0, 4))) : Optional.empty();
        grove = timber ? Optional.of(WorkshopGrove.capture(this)) : Optional.empty();
        warehouse = new SubjectId("container:workshop");
        stores = List.of(ContainerRecord.storage(warehouse, home, 27, StorageBlockKind.BARREL,
                new ResourceStoragePolicy(new ShipmentEndpoint.Storage(home, warehouse, floor, Optional.empty(), floor),
                        ResourceStorageFilter.all(), 0, ResourceStorageRole.WAREHOUSE)));
        var installed = new ArrayList<>(List.of(
                station("forge", ProductionEquipment.FORGE, ProductionStationSpec.Capability.FABRICATION, 3),
                station("oven", ProductionEquipment.BENCH, ProductionStationSpec.Capability.BAKING, 6)));
        if (carpentry) installed.add(station("saw", ProductionEquipment.WOODWORKING, ProductionStationSpec.Capability.WOODWORKING, 9));
        stations = List.copyOf(installed);
        dispatch = owner(CanonicalOwnerId.Kind.LOGISTICS, home);
        cultivation = owner(CanonicalOwnerId.Kind.CULTIVATION, home);
        var materials = new TreeMap<>(Map.of("minecraft:wheat", 12, "minecraft:oak_planks", 12));
        if (emptyGranary) materials.remove("minecraft:wheat");
        if (timber) materials.remove("minecraft:oak_planks");
        if (stone > 0) materials.put("minecraft:cobblestone", stone);
        var lots = new TreeMap<SubjectId, ResourceLot>();
        var quantities = new TreeMap<SubjectId, Integer>();
        materials.forEach((kind, count) -> {
            var id = new SubjectId("lot:opening-" + lots.size());
            lots.put(id, new ResourceLot(id, home, kind, count, "authored-opening", List.of()));
            quantities.put(id, count);
        });
        var ledger = FungibleResourceLedger.empty();
        if (!lots.isEmpty()) {
            var account = new CustodyAccount(new SubjectId("custody:opening"), new ResourceCustody.Container(warehouse), quantities, Map.of());
            ledger = new FungibleResourceLedger(lots, Map.of(), Map.of(account.id(), account), Map.of());
        }
        var custody = owner(CanonicalOwnerId.Kind.RESOURCE_CUSTODY, home);
        var endpoints = new ArrayList<>(stores);
        for (var station : stations) {
            var installation = station.station();
            endpoints.add(new ContainerRecord(installation.containerId(), home, installation.inventorySize(),
                    ContainerPurpose.PRODUCTION_STATION, Optional.of(installation), Optional.empty()));
        }
        ports = endpoints.stream().map(this::port).toList();
        stock = new ResourceStockGenesis(home, ledger, ports).initial(world.worldId());
        var hoe = tool("stone_hoe", 6, serviceable ? 0 : 130, activity.owner(), ActorActivityKind.PRODUCTION);
        var opening = new ArrayList<>(List.of(hoe));
        if (equipped) opening.add(tool("stone_pickaxe", 7, 0, mine.owner(), ActorActivityKind.EXTRACTION));
        grove.ifPresent(wood -> opening.add(tool("stone_axe", 8, 0, wood.owner(), ActorActivityKind.FORESTRY)));
        if (layout == QuarryLayout.SEPARATE_PICKS) opening.add(tool("stone_pickaxe", "spare", 9, 0, mine.owner(), ActorActivityKind.EXTRACTION));
        tools = List.copyOf(opening);
    }

    CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId id) {
        return new CanonicalOwnerId(world.worldId(), kind, id);
    }

    ResourceStockGenesis.Source port(ContainerRecord container) {
        var at = container.productionStation().map(spec -> spec.socketSurface().support().offset(0, 1, 0))
                .orElseGet(() -> floor.support().offset(0, 1, -1));
        var surface = new ContainerSurface(container.id(), at, ContainerSurfaceStatus.ACTIVE);
        var lease = new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(container.id()), container.id(),
                new SubjectId("provider:offline-cold"), 1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null);
        return new ResourceStockGenesis.Source(container, surface, lease);
    }

    private ExactEquipmentState tool(String kind, int slot, int damage, CanonicalOwnerId permitted, ActorActivityKind use) {
        return tool(kind, kind, slot, damage, permitted, use);
    }

    private ExactEquipmentState tool(String kind, String identity, int slot, int damage,
            CanonicalOwnerId permitted, ActorActivityKind use) {
        var item = "minecraft:" + kind;
        var stack = new ExactItemStack(new SubjectId("item:" + identity), home, item, 1,
                new InventoryCustody.ContainerSlot(warehouse, slot), new ItemCondition(rules.tools().require(item).durability(), damage));
        var uses = new HashMap<CanonicalOwnerId, Set<ActorActivityKind>>();
        uses.put(permitted, Set.of(use));
        uses.put(dispatch, Set.of(ActorActivityKind.COURIER));
        uses.put(activity.owner(), Set.of(ActorActivityKind.PRODUCTION));
        uses.put(cultivation, Set.of(ActorActivityKind.FIELD_HARVEST));
        return ExactEquipmentState.fresh(owner(CanonicalOwnerId.Kind.EXACT_CUSTODY, stack.id()), stack, uses);
    }

    private ProductionStationOwnerState station(String key, ProductionEquipment.Id equipment, ProductionStationSpec.Capability capability, int offset) {
        var support = floor.support().offset(0, 0, offset);
        var station = new ProductionStationSpec(new SubjectId("station:" + key), new SubjectId("building:" + key),
                new SubjectId("container:" + key), equipment, capability, new ProductionStationSpec.WorkplaceId(key),
                new SurfaceAnchor(support), new SurfaceAnchor(support.offset(0, 0, 1)), FacilityFacing.NORTH,
                List.of(0, 1), 2, OptionalInt.of(3), OptionalInt.of(4));
        return ProductionStationOwnerState.fresh(registration, home, station);
    }

    private ExtractionOwnerState.Source quarry(String name, int offset) {
        var rock = rules.extraction().source();
        var face = floor.support().offset(12, 0, offset);
        var stand = new SurfaceAnchor(face.offset(-1, 0, 0));
        var cut = new ExtractionLayout.Cell(1, face, stand, rock, Set.of());
        if (world.terrain().surveyedTerrain().isPresent()) {
            var geology = world.terrain().surveyedTerrain().orElseThrow();
            var actual = geology.cellAt(face).flatMap(cell -> cell.observedState()).orElseThrow();
            if (!actual.kind().equals(rock.before().kind()) || !actual.properties().equals(rock.before().properties()))
                throw new IllegalArgumentException("authored ore differs from the extraction preimage");
        }
        var layout = ExtractionLayout.surveyed(List.of(cut), List.of(stand), stand, Map.of(stand.support(), rock.before()));
        var areaId = new SubjectId("area:" + name);
        var target = new NativeMineralTarget(areaId, rock.id(), face, FacilityFacing.WEST, stand);
        // The natural profile has an actual survey digest. The flat control
        // declares its synthetic sources; each still requires surveyed admission.
        var survey = world.terrain().surveyedTerrain();
        var producer = survey.map(value -> value.producer())
                .orElse(io.farfrontier.palemirror.frontier.v3.worldgen.WorldTerrainSurvey.Producer.NATIVE_GENERATOR);
        var digest = survey.map(value -> value.data().sha256()).orElseGet(() -> {
            var declaration = List.of("workshop-single-contact-v1", world.canonicalSha256(), rules.contentSha256(),
                    home.value(), face, stand.support(), rock.id(), rock.before().kind(),
                    new TreeMap<>(rock.before().properties()));
            return ScenarioRun.sha(ScenarioRun.JSON.toJson(declaration).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        });
        var origin = new ExtractionOrigin.Surveyed(producer, world.worldId(), digest, target);
        var site = new ExtractionSite(new SubjectId("site:" + name), home, layout, Set.of(), origin);
        var deposit = ExtractionDeposit.initial(site, Set.of(cut.id()));
        var observed = new HashMap<BlockPosition, BlockExtraction.Block>();
        MiningSurface.footprint(layout).forEach(pos -> observed.put(pos,
                pos.y() == face.y() ? rock.before() : new BlockExtraction.Block("minecraft:air", Map.of())));
        var image = MiningSurface.capture(deposit, Optional.empty(), observed, Set.of());
        var area = new SiteUseState.Area(areaId, SiteUseState.Kind.EXTRACTION,
                new BlockVolume(face.offset(-2, -2, -2), face.offset(2, 3, 2)), Set.of(home));
        return new ExtractionOwnerState.Source(image.deposit(), new SiteUseState.Operation(area.kind(), site.id()),
                Map.of(area.id(), area), Set.of(new SiteUseState.Grant(area.id(), area.kind(), home, 1)), Optional.of(image.surface()));
    }

    CultivationWorkload fieldDemand(CultivationOwnerState field, SettlementEconomyState economy,
            Map<ResourceSiteKind, Long> demand) {
        return CultivationWorkload.assess(world, SettlementDailySchedule.from(rules.residentLife()),
                field.fields(), home, living, demand, economy.permissions(),
                CultivationWorkload.receivingStores(rules, home, stores), Map.of());
    }

    private SupplyPlanningWindow window() { return new SupplyPlanningWindow(96000); }

    Map<String, Long> miningBudget() {
        var labour = new TreeMap<String, Long>();
        long budget = window().workTicks(SettlementDailySchedule.from(rules.residentLife()));
        for (var worker : living) if (worker.capability(HumanCapability.EXTRACTION) > 0)
            labour.put(worker.id().value(), budget);
        return labour;
    }

    SettlementProductionPlan review() {
        return review(economy, stock, tools, mine, 0);
    }

    SettlementProductionPlan review(SettlementEconomyState economy, ResourceStockState stock,
            List<ExactEquipmentState> tools, ExtractionOwnerState mine, long tick) {
        var window = window();
        var labour = miningBudget();
        var wear = EquipmentWearValuation.read(rules, stations.stream().map(ProductionStationOwnerState::station).toList());
        var capacity = OwnedMiningWork.planningCapacity(rules, mine, labour,
                OwnedMiningWork.travelEstimate(rules, home, town.anchor(), stock, stores),
                need -> rules.tools().definitions().values().stream().filter(tool -> tool.supports(need))
                        .map(ToolDefinition::itemKind).filter(wear::containsKey).mapToLong(wear::get).min().orElse(0),
                tools.stream().flatMap(tool -> tool.currentItem().stream()).toList(), living, tick);
        var needs = openingField.map(field -> {
            var food = HouseholdFoodDemand.calculate(rules, living, activity, stock, tick);
            var demand = OwnedCropDemand.read(rules, food, Map.of());
            return fieldDemand(field, economy, demand).equipmentNeeds();
        }).orElseGet(() -> {
            // Deliberately fixed demand of the small tool-only control.
            var operation = new ToolRequirement(ToolAbilities.TILL, 0, 1);
            return List.of(new EquipmentDemand("field", List.of(operation), 1, 2, 150));
        });
        var input = new OwnedProductionDemand.Input(rules, home, stock, stores, needs, tools, activity, stations, living,
                Map.of(), capacity.processes(), tick, window, capacity.wearExpenses()).withSourceWitnesses(new TreeMap<>(capacity.witnesses()));
        var result = OwnedProductionDemand.calculate(input);
        return SettlementProductionPlanning.choose(rules, economy, stock, stores, tools, living, activity, stations, List.of(), result, tick);
    }
}
