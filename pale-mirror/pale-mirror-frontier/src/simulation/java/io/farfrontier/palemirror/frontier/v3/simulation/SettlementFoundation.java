package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierGenesisCodec;
import io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationGeometryState;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import java.util.*;

/** The immutable image precedes all owner activations. No survey from a played
 * region, equipment repair or saved shipment is allowed to initialise it. */
final class SettlementFoundation {
    final FrontierGenesisCodec.Image image;
    final FrontierBootstrap world;
    // The sealed bootstrap never changes. Only acknowledged owner images enter the
    // navigation view, using the same regional geometry facts as the runtime.
    private FrontierWorldState projection;
    /** The sealed world before any owner publication. */
    final FrontierWorldState origin;
    private final List<Map<String, Object>> revisions = new ArrayList<>();

    FrontierWorldState geography() { return projection; }
    List<Map<String, Object>> geographyRevisions() { return List.copyOf(revisions); }

    void publishForest(ForestryOwnerState before, ForestryOwnerState after, long now) {
        var next = projection.forest();
        for (var entry : after.sources().entrySet()) {
            var earlier = before.sources().get(entry.getKey());
            if (entry.getValue() == earlier) continue;
            var tree = entry.getValue().tree();
            // A grove place is no tree of the survey: the map learns of it here.
            if (tree.declaration().inGrove() && !next.treeDirectory().containsKey(tree.declaration().id())) next = next.admit(tree.declaration());
            var actual = next.require(earlier == null ? tree.reference() : earlier.tree().reference());
            if (tree.equals(actual)) continue;
            if (earlier != null && !earlier.tree().equals(actual)) throw new IllegalStateException("stale forest publication");
            next = tree.reference().equals(actual.reference()) ? next.replace(actual, tree) : next.regrow(actual, tree);
        }
        if (next != projection.forest()) project(FrontierWorldStateUpdate.begin().forest(next), now, "TIMBER", after.revision());
    }

    void publishDeposits(ExtractionOwnerState next, LandUseOwnerState land, long now) {
        var sites = projection.extractionSites();
        var deposits = new TreeMap<>(sites.deposits());
        var blocked = new HashSet<BlockPosition>();
        var operations = new HashMap<>(projection.siteUses().operations());
        for (var source : next.sources().values()) {
            var rights = land.rights().operations().get(source.operation());
            if (!source.grants().equals(rights)) throw new IllegalStateException("mine lost its parcel " + source.operation());
            deposits.put(source.deposit().site().id(), source.deposit());
            operations.put(source.operation(), rights);
            source.surface().ifPresent(view -> blocked.addAll(view.blocked()));
        }
        var exclusions = sites.geologicalExclusions().invalidate(blocked);
        if (deposits.equals(sites.deposits()) && exclusions == sites.geologicalExclusions()) return;
        var mines = new ExtractionSiteState(deposits, Map.of(), 1, exclusions, sites.geology(), sites.knowledge());
        var grants = new TreeMap<SubjectId, SiteUseState.Grant>();
        operations.values().forEach(rights -> rights.forEach(grant -> {
            if (!grant.equals(land.rights().grants().get(grant.area()))) throw new IllegalStateException("stale site grant");
            grants.put(grant.area(), grant);
        }));
        var rights = new SiteUseState(land.rights().revision(), land.rights().areas(), grants, operations);
        project(FrontierWorldStateUpdate.begin().siteUses(rights).extractionSites(mines), now, "EXTRACTION", next.revision());
    }

    void publishCrops(CultivationOwnerState next, LandUseOwnerState land, long now) {
        if (projection.resourceSites().equals(next.fields())) return;
        project(FrontierWorldStateUpdate.begin().siteUses(land.rights()).resourceSites(next.fields()),
                now, "CULTIVATION", next.revision());
    }

    /** The server looks at a block when a route asks for it: the floor a miner has just opened is no surface of
     * the first survey. This map holds the same answer. False when nothing new can be told about these blocks. */
    boolean answer(Collection<BlockPosition> asked, long now) {
        var fresh = asked.stream().filter(position -> !projection.navigationGeometry().cells().containsKey(position)).toList();
        if (fresh.isEmpty()) return false;
        var positions = new HashSet<>(answered(projection.navigationGeometry()));
        positions.addAll(fresh);
        project(FrontierWorldStateUpdate.begin(), positions, now, "OBSERVATION", projection.navigationGeometry().revision());
        return true;
    }

    private Set<BlockPosition> answered(NavigationGeometryState ground) {
        if (ground.cells().size() == origin.navigationGeometry().cells().size()) return Set.of();
        var positions = new HashSet<>(ground.cells().keySet());
        positions.removeAll(origin.navigationGeometry().cells().keySet());
        return positions;
    }

    private void project(FrontierWorldStateUpdate changes, long now, String domain, long publication) {
        project(changes, answered(projection.navigationGeometry()), now, domain, publication);
    }

    /** Earlier answers are read again: the block may since have been dug, planted or felled. */
    private void project(FrontierWorldStateUpdate changes, Set<BlockPosition> looked, long now, String domain, long publication) {
        var prior = projection.navigationGeometry();
        var nav = new NavigationGeometryState(Math.incrementExact(prior.revision()), origin.navigationGeometry().cells(),
                prior.definitions(), prior.surveys(), prior.passages());
        projection = projection.withChanges(changes.navigationGeometry(nav));
        if (!looked.isEmpty()) {
            var ground = KnownPedestrianGround.forFrontier(projection);
            var cells = new HashMap<>(nav.cells());
            for (var position : looked) cells.put(position, NavigationObservation.known(ground.collisionAt(position).orElseThrow(() ->
                    new IllegalStateException("mapped block has no collision " + position))));
            nav = new NavigationGeometryState(nav.revision(), cells, nav.definitions(), nav.surveys(), nav.passages());
            projection = projection.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(nav));
        }
        revisions.add(Map.of("tick", now, "layer", domain, "publication", publication, "before", prior.revision(), "revision", nav.revision()));
    }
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
        origin = surveyed(FrontierWorldState.initial(world, image.forest()));
        projection = origin;
        var origins = InitialResourceDeclarations.from(world, projection.inventory());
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

    /** The server declares the shape of every surveyed block state before its first tick. Without them grass or
     * leaves over an opened mine or field are unknown blocks. Here the shapes come from the same native survey. */
    private static FrontierWorldState surveyed(FrontierWorldState initial) {
        var prior = initial.navigationGeometry();
        var shapes = new HashMap<>(prior.definitions());
        for (var cell : initial.bootstrap().terrain().surveyedTerrain().orElseThrow().data().palette()) {
            var block = cell.observedState().orElseThrow();
            var known = shapes.putIfAbsent(block, NavigationObservation.known(cell));
            if (known != null && !known.equals(NavigationObservation.known(cell)))
                throw new IllegalArgumentException("survey holds two shapes of " + block);
        }
        return initial.withChanges(FrontierWorldStateUpdate.begin().navigationGeometry(closed(initial.bootstrap(), new NavigationGeometryState(
                Math.incrementExact(prior.revision()), prior.cells(), shapes, prior.surveys(), prior.passages()))));
    }

    /** The server surveys further ground when a walk asks for it. This map ends, and a question about the ground
     * behind its edge would never be answered. The columns around it are known to hold nothing to stand on. */
    static NavigationGeometryState closed(FrontierBootstrap world, NavigationGeometryState ground) {
        var terrain = world.terrain().surveyedTerrain().orElseThrow().data();
        var air = terrain.palette().stream().filter(cell -> cell.observedState().orElseThrow().kind().equals("minecraft:air")).findFirst().orElseThrow();
        int[] starts = java.util.stream.IntStream.rangeClosed(0, SurveyedTerrain.COLUMNS_PER_TILE).toArray();
        short[] ends = new short[SurveyedTerrain.COLUMNS_PER_TILE], cells = ends.clone(), support = ends.clone();
        Arrays.fill(ends, (short) terrain.maxY()); Arrays.fill(support, SurveyedTerrain.NO_GROUND);
        var empty = new SurveyedTerrain.Tile(terrain.minY(), terrain.maxY(), starts, ends, cells, support);
        var edge = new TreeSet<>(Comparator.comparingInt(PedestrianGeometryRevision.Region::x).thenComparingInt(PedestrianGeometryRevision.Region::z));
        for (var tile : terrain.tiles().keySet()) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            var beside = new PedestrianGeometryRevision.Region(tile.x() + x, tile.z() + z);
            if (!terrain.tiles().containsKey(beside) && world.bounds().contains(new BlockPosition(beside.x() << 4, 0, beside.z() << 4))
                    && world.bounds().contains(new BlockPosition((beside.x() << 4) + 15, 0, (beside.z() << 4) + 15))) edge.add(beside);
        }
        for (var region : edge) ground = ground.surveyed(new SurveyedTerrain(terrain.minY(), terrain.maxY(), List.of(air), Map.of(region, empty)));
        return ground;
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
