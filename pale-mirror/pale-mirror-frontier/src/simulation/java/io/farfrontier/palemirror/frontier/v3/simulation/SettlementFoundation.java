package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec;
import java.util.*;

/** The immutable image precedes all owner activations. No survey from a played
 * region, equipment repair or saved shipment is allowed to initialise it. */
final class SettlementFoundation {
    final FrontierGenesisCodec.Image image;
    final FrontierBootstrap world;
    final FrontierWorldState geography;
    final SubjectId home;
    final WorldRegistration registration;
    final List<ResidentProfile> people;
    final ResourceStockState stock;
    final SettlementActivityState activities;
    final List<ExactEquipmentState> implementsById;
    final List<ProductionStationOwnerState> stations;
    final CultivationOwnerState cultivation;
    final ForestryOwnerState forestry;
    final ExtractionOwnerState extraction;
    final List<ContainerRecord> storage;
    final List<ResourceStockGenesis.Source> ports;
    final SettlementEconomyState economy;

    SettlementFoundation(FrontierGenesisCodec.Image image) {
        this.image = image;
        world = image.bootstrap();
        if (world.settlements().size() != 1 || world.residentCount() != 30 || world.terrain().surveyedTerrain().isEmpty())
            throw new IllegalArgumentException("settlement requires one surveyed town with exactly thirty residents");
        var town = world.settlements().getFirst();
        home = town.id();
        var geometryIdentity = world.canonicalSha256();
        registration = new WorldRegistration(owner(CanonicalOwnerId.Kind.WORLD_REGISTRATION, new SubjectId("world:root")),
                UUID.nameUUIDFromBytes(HexFormat.of().parseHex(geometryIdentity)), world.seed(), geometryIdentity);
        geography = FrontierWorldState.initial(world, image.forest());
        var origins = InitialResourceDeclarations.from(world, geography.inventory());
        var roster = OwnedActorDeclaration.of(world);
        people = town.residents().stream().map(worker -> roster.get(worker.id()).profile().orElseThrow()).toList();
        var ids = people.stream().map(ResidentProfile::id).collect(java.util.stream.Collectors.toCollection(TreeSet::new));
        if (ids.size() != 30 || origins.stock().size() != 1) throw new IllegalArgumentException("invalid household or stock scope");
        stock = origins.stock().getFirst().initial(world.worldId());
        if (!stock.owner().subject().equals(home)) throw new IllegalArgumentException("foreign opening stock");
        activities = SettlementActivityState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home), ids, world.ruleset().residentLife());
        economy = SettlementEconomyState.fresh(owner(CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home), SettlementWorkPolicy.initial(town, world.ruleset().labour(), GrayboxQuarryPlan.producerSettlements(world).contains(town)));
        implementsById = origins.equipment().stream().map(seed -> seed.initial(world.worldId())).toList();
        ports = List.copyOf(origins.stock().getFirst().sources());
        storage = ports.stream().map(ResourceStockGenesis.Source::container)
                .sorted(Comparator.comparing(ContainerRecord::id)).toList();
        stations = storage.stream().flatMap(store -> store.productionStation().stream())
                .map(spec -> ProductionStationOwnerState.fresh(registration, home, spec)).toList();
        cultivation = CultivationOwnerState.fresh(registration, home);
        forestry = ForestryOwnerState.fresh(owner(CanonicalOwnerId.Kind.FORESTRY, home));
        extraction = ExtractionOwnerState.fresh(owner(CanonicalOwnerId.Kind.EXTRACTION, home));
    }

    CanonicalOwnerId owner(CanonicalOwnerId.Kind kind, SubjectId actor) {
        return new CanonicalOwnerId(world.worldId(), kind, actor);
    }

    Map<String, Object> declaration() {
        var facts = new TreeMap<String, Object>();
        var rules = world.ruleset();
        facts.put("world", world.worldId().value());
        facts.put("genesis", world.canonicalSha256());
        facts.put("seed", world.seed());
        facts.put("settlement", home.value());
        facts.put("profile", "settlement");
        facts.put("rules", rules.id());
        facts.put("rulesSha256", rules.contentSha256());
        facts.put("dayTicks", rules.residentLife().dayTicks());
        facts.put("bounds", world.bounds());
        facts.put("surveyRegions", world.terrain().surveyedTerrain().orElseThrow().tiles().size());
        facts.put("initialPlots", world.initialFieldLayouts().size());
        facts.put("forestRegions", image.forest().regions().size());
        facts.put("trees", image.forest().regions().values().stream().mapToInt(Map::size).sum());
        facts.put("buildings", world.settlements().getFirst().structures().stream().map(row -> row.id().value()).sorted().toList());
        var residents = new TreeMap<String, Object>();
        var population = OwnedActorDeclaration.of(world);
        for (var person : people) {
            var household = activities.people().get(person.id());
            var rights = new TreeMap<String, Integer>();
            economy.permissions().priorities().forEach((kind, grants) -> {
                if (grants.containsKey(person.id())) rights.put(kind.name(), grants.get(person.id()));
            });
            var declaration = world.settlements().getFirst().residents().stream().filter(raw -> raw.id().equals(person.id()))
                    .findFirst().orElseThrow();
            residents.put(person.id().value(), Map.of("home", person.settlementId().value(),
                    "role", declaration.role().name(), "permissions", rights,
                    "physical", population.get(person.id()).initialLocation().supportingSurface(),
                    "nutrition", household.nutrition(), "foodConsumed", household.mealsConsumed(),
                    "meal", household.meal().isPresent(), "production", household.production().isPresent()));
        }
        facts.put("residents", residents);
        var lots = new TreeMap<String, Object>();
        stock.resources().accounts().forEach((id, account) -> account.lotQuantities().forEach((key, quantity) -> {
            var lot = stock.resources().lots().get(key);
            lots.put(id.value() + "/" + key.value(), Map.of("lot", key.value(), "owner", lot.economicOwnerId().value(),
                    "account", id.value(), "custody", account.custody(), "kind", lot.itemKind(), "quantity", quantity));
        }));
        facts.put("resources", lots);
        facts.put("labourPolicy", economy.permissions().minimumLocalStaff());
        var items = new TreeMap<String, Object>();
        for (var equipment : implementsById) {
            var stack = equipment.item();
            var definition = rules.tools().require(stack.itemKind());
            if (items.putIfAbsent(stack.id().value(), Map.of("kind", stack.itemKind(), "custody", stack.custody(),
                    "condition", stack.condition(), "reserve", definition.maintenanceReserve(),
                    "serviceWear", definition.usableWear(stack.condition(), 1))) != null)
                throw new IllegalArgumentException("duplicate exact tool");
        }
        facts.put("tools", items);
        facts.put("containers", storage.stream().map(store -> store.id().value()).toList());
        facts.put("stations", stations.stream().map(station -> station.station().id().value()).toList());
        return facts;
    }
}
