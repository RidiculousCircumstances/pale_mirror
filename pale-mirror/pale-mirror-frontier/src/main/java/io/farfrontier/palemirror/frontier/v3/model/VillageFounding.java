package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;
import java.util.*;

/** Founds a village on surveyed land: composes it, prepares one common ground and admits every building on it.
 * The cheapest composition that passes the usual checks of paving and buildings is taken. */
final class VillageFounding {
    record Founded(TerrainSurfacePlan terrain, SettlementLayoutPlanner.Result plan) { }
    private record Candidate(VillagePlanner.Plan plan, VillageGround ground, double cost) { }
    private record Input(long seed, SubjectId settlement, BuildingStyleId style, TerrainColumn centre, TerrainSurfacePlan terrain, WorldBounds world,
            List<SettlementLayoutPlanner.Request> requests, SubjectId home, FarmsteadPlanner.Rules farm) { }
    private static final BoundedValueMemo<Input, Founded> FOUNDED = new BoundedValueMemo<>(8);
    private static final int COMPOSITIONS = 24;

    private VillageFounding() { }

    static Founded found(long seed, SubjectId settlement, BuildingStyleId style, TerrainColumn centre, TerrainSurfacePlan terrain, WorldBounds world,
            List<SettlementLayoutPlanner.Request> requests, SubjectId home, FarmsteadPlanner.Rules farm) {
        var input = new Input(seed, settlement, style, centre, terrain, world, List.copyOf(requests), home, farm);
        return FOUNDED.get(input, () -> found(input));
    }
    private static Founded found(Input input) {
        var land = new VillageLand(input.terrain(), new BlockPosition(input.centre().x(), 0, input.centre().z()));
        var items = new ArrayList<VillagePlanner.Item>();
        for (int i = 0; i < input.requests().size(); i++) {
            var request = input.requests().get(i); var definition = BuildingCatalog.standard().require(request.content(), request.function());
            var parcel = definition.placement(new BlockPosition(0, 0, 0), FacilityFacing.NORTH).volume(definition.parcel());
            if (request.function() == StructureKind.FARM) continue;
            var door = definition.placement(new BlockPosition(0, 0, 0), FacilityFacing.NORTH).world(definition.primaryEntranceDefinition().supports().getFirst());
            int width = parcel.max().x() - parcel.min().x();
            items.add(new VillagePlanner.Item(i, request.function(), width, parcel.max().z() - parcel.min().z(), door.x() - parcel.min().x() - width / 2));
        }
        var candidates = new ArrayList<Candidate>(); String reason; var reasons = new TreeMap<String, Integer>();
        for (var plan : new VillagePlanner(land, items, Objects.hash(input.seed(), input.home().value())).plans(COMPOSITIONS)) try {
            var ground = new VillageGround(input.terrain(), land, plan, input.requests());
            candidates.add(new Candidate(plan, ground, plan.cost() + ground.moved() + Math.max(0, ground.deepest() - 4) * 250));
        } catch (VillageGround.Unsuitable unsuitable) { reason = unsuitable.getMessage(); reasons.merge(reason.replaceAll("structure:.*", ""), 1, Integer::sum); }
        candidates.sort(Comparator.comparingDouble(Candidate::cost));
        for (var candidate : candidates) try { return admit(input, land, candidate); }
        catch (IllegalArgumentException unsuitable) { reason = unsuitable.getMessage(); reasons.merge(reason, 1, Integer::sum); }
        throw new IllegalArgumentException("no place for a village at " + input.centre() + ": " + reasons);
    }
    private static Founded admit(Input input, VillageLand land, Candidate candidate) {
        var ground = candidate.ground(); var terrain = ground.terrain();
        var first = SettlementLayoutPlanner.village(input.settlement(), input.style(), site(land, candidate), terrain, input.world(), input.requests(), input.farm(), Optional.empty());
        var farm = first.buildings().stream().filter(building -> building.kind() == StructureKind.FARM).findFirst();
        if (farm.isEmpty()) return new Founded(terrain, first);
        var building = farm.orElseThrow();
        if (!ground.addFarm(building.placement().volume(building.definition().parcel()), BuildingSitePlan.compile(terrain, building).groundY(), first.layout().paving()))
            return new Founded(terrain, first);
        try {
            var joined = ground.terrain();
            return new Founded(joined, SettlementLayoutPlanner.village(input.settlement(), input.style(), site(land, candidate), joined, input.world(), input.requests(), input.farm(), farm));
        } catch (IllegalArgumentException rough) { return new Founded(terrain, first); }
    }
    /** The composition in world coordinates, ready for the shared admission of buildings and paving. */
    record Site(TerrainColumn centre, Set<TerrainColumn> streets, List<TerrainColumn> main, List<Place> places) { }
    record Place(int request, BlockPosition anchor, FacilityFacing facing, TerrainColumn access) { }

    private static Site site(VillageLand land, Candidate candidate) {
        var plan = candidate.plan(); var ground = candidate.ground(); var streets = new LinkedHashSet<TerrainColumn>();
        for (int x = 0; x < VillageLand.SIDE; x++) for (int z = 0; z < VillageLand.SIDE; z++)
            if (ground.use(x, z) == VillageGround.Use.STREET || ground.use(x, z) == VillageGround.Use.SQUARE) streets.add(world(land, new TerrainColumn(x, z)));
        return new Site(world(land, plan.centre()), streets, plan.streets().getFirst().line().stream().map(at -> world(land, at)).toList(),
                plan.lots().stream().sorted(Comparator.comparingInt(lot -> lot.item().request())).map(lot -> {
                    var request = candidate.ground().request(lot);
                    var definition = BuildingCatalog.standard().require(request.content(), request.function());
                    return new Place(lot.item().request(), ground.anchor(lot, definition), lot.facing(), world(land, ground.access(lot, request)));
                }).toList());
    }
    private static TerrainColumn world(VillageLand land, TerrainColumn at) { return new TerrainColumn(land.originX + at.x(), land.originZ + at.z()); }
}
