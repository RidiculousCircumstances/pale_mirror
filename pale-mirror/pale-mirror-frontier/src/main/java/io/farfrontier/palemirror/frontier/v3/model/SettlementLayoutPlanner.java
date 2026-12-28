package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.buildings.*;

import java.util.*;

/** Bounded genesis compiler. Exact content parcels, not nominal function sizes, allocate land. */
public final class SettlementLayoutPlanner {
    public record Request(SubjectId buildingId, StructureKind function, BuildingPlanRef content) {}

    public record Result(List<SettlementStructure> buildings, SettlementLayout layout) {
        public Result {
            buildings = List.copyOf(buildings);
            layout.requireBuildings(buildings);
        }
    }

    private record Input(
            long seed,
            SubjectId owner,
            BuildingStyleId style,
            BlockPosition center,
            TerrainSurfacePlan terrain,
            WorldBounds bounds,
            List<Request> requests,int streetExtent,SubjectId declarationHome,Optional<FarmsteadPlanner.Rules> farmstead) {
        private Input {
            requests = List.copyOf(requests);
        }
    }

    private static final BoundedValueMemo<Input, Result> PLANS = new BoundedValueMemo<>(64);

    public static Result plan(
            long seed,
            SubjectId settlementId,
            BuildingStyleId style,
            BlockPosition center,
            TerrainSurfacePlan terrain,
            WorldBounds world,
            List<Request> requests) {
        return plan(seed,settlementId,style,center,terrain,world,requests,SettlementLayoutRules.standard().streetExtent());
    }
    public static Result plan(long seed,SubjectId settlementId,BuildingStyleId style,BlockPosition center,
            TerrainSurfacePlan terrain,WorldBounds world,List<Request> requests,int streetExtent) {
        return plan(seed,settlementId,style,center,terrain,world,requests,streetExtent,settlementId);
    }
    public static Result plan(long seed,SubjectId settlementId,BuildingStyleId style,BlockPosition center,
            TerrainSurfacePlan terrain,WorldBounds world,List<Request> requests,int streetExtent,SubjectId declarationHome) {
        return plan(seed,settlementId,style,center,terrain,world,requests,streetExtent,declarationHome,Optional.empty());
    }
    static Result plan(long seed,SubjectId settlementId,BuildingStyleId style,BlockPosition center,TerrainSurfacePlan terrain,WorldBounds world,
            List<Request> requests,int streetExtent,SubjectId declarationHome,Optional<FarmsteadPlanner.Rules> farmstead) {
        if(streetExtent<32 || streetExtent>160)throw new IllegalArgumentException("invalid declared street extent");
        return PLANS.get(new Input(seed,settlementId,style,center,terrain,world,requests,streetExtent,declarationHome,farmstead),
                ()->compile(seed,settlementId,style,center,SettlementLayoutTerrain.observed(terrain),world,requests,streetExtent,declarationHome,farmstead));
    }

    /** Advisory only. Same content/plot/frontage algorithm, supplied with explicitly estimated geometry. */
    public static Result forecast(long seed,SubjectId settlementId,BuildingStyleId style,BlockPosition center,
            BuildingSiteSurvey estimated,WorldBounds world,List<Request> requests,int streetExtent) {
        return forecast(seed,settlementId,style,center,estimated,world,requests,streetExtent,settlementId);
    }
    public static Result forecast(long seed,SubjectId settlementId,BuildingStyleId style,BlockPosition center,
            BuildingSiteSurvey estimated,WorldBounds world,List<Request> requests,int streetExtent,SubjectId declarationHome) {
        if(streetExtent<32 || streetExtent>160)throw new IllegalArgumentException("invalid declared street extent");
        return compile(seed,settlementId,style,center,SettlementLayoutTerrain.estimated(estimated),world,List.copyOf(requests),streetExtent,declarationHome,Optional.empty());
    }

    private static Result compile(
            long seed,
            SubjectId settlementId,
            BuildingStyleId style,
            BlockPosition center,
            SettlementLayoutTerrain terrain,
            WorldBounds world,
            List<Request> requests,int streetExtent,SubjectId declarationHome,Optional<FarmsteadPlanner.Rules> farmstead) {
        var policy = SettlementLayoutRules.standard();
        int variation = Math.floorMod(Objects.hash(seed, declarationHome), 3);
        String scheme = List.of("crossroads", "spine", "courtyards").get(variation);
        int extent = streetExtent, half = policy.streetHalfWidth();
        var lines = new LinkedHashSet<TerrainColumn>();
        if (variation == 0) {
            line(lines, -extent, 0, extent, 0);
            line(lines, 0, -extent, 0, extent);
        } else if (variation == 1) {
            line(lines, 0, -extent, 0, extent);
            for (int z : new int[] {-extent / 2, extent / 2}) line(lines, -extent, z, extent, z);
        } else {
            int edge = extent / 2;
            line(lines, -edge, -edge, edge, -edge);
            line(lines, -edge, edge, edge, edge);
            line(lines, -edge, -extent, -edge, extent);
            line(lines, edge, -extent, edge, extent);
            line(lines, -extent, 0, extent, 0);
        }
        var road = new LinkedHashSet<BlockPosition>();
        for (var point : lines)
            for (int dx = -half; dx <= half; dx++)
                for (int dz = -half; dz <= half; dz++) {
                    int x = center.x() + point.x() + dx, z = center.z() + point.z() + dz;
                    var support = new BlockPosition(x, terrain.supportYAt(x, z), z);
                    if (!world.contains(support))
                        throw new IllegalArgumentException("settlement street outside world");
                    road.add(support);
                }
        // Keep departure corridors free before allocating plots. They are real initial
        // streets, not a runtime permission to tunnel through a later house.
        var fronts = new ArrayList<SurfaceAnchor>();
        for (var point : lines)
            if (Math.abs(point.x()) == extent || Math.abs(point.z()) == extent) {
                int dx = Math.abs(point.x()) > Math.abs(point.z()) ? Integer.signum(point.x()) : 0;
                int dz = dx == 0 ? Integer.signum(point.z()) : 0;
                for (int step = 1; step <= policy.departureLength(); step++)
                    for (int x = -half; x <= half; x++)
                        for (int z = -half; z <= half; z++) {
                            int wx = center.x() + point.x() + dx * step + x,
                                    wz = center.z() + point.z() + dz * step + z;
                            var support = new BlockPosition(wx, terrain.supportYAt(wx, wz), wz);
                            if (!world.contains(support))
                                throw new IllegalArgumentException(
                                        "settlement departure outside world");
                            road.add(support);
                        }
                int x = center.x() + point.x() + dx * policy.departureLength(),
                        z = center.z() + point.z() + dz * policy.departureLength();
                fronts.add(SurfaceAnchor.at(x, terrain.supportYAt(x, z), z));
            }
        // Keep the physically connected proposal before assigning any plot to it.
        // Stranded decorative edge cells are not streets and acquire no frontage/extension authority.
        var connected=new SettlementPavingGeometry(terrain,world,List.of(),road).component(
                new BlockPosition(center.x(),terrain.supportYAt(center.x(),center.z()),center.z()));
        if(connected.isEmpty())throw new IllegalArgumentException("settlement centre has no known public ground access");
        road.retainAll(connected);
        fronts.removeIf(front->!road.contains(front.support()));
        if(fronts.isEmpty())throw new IllegalArgumentException("settlement has no connected departure front");
        var ordered = new ArrayList<>(lines);
        ordered.removeIf(point->!road.contains(new BlockPosition(center.x()+point.x(),
                terrain.supportYAt(center.x()+point.x(),center.z()+point.z()),center.z()+point.z())));
        ordered.sort(
                Comparator.comparingInt((TerrainColumn p) -> Math.abs(p.x()) + Math.abs(p.z()))
                        .thenComparingInt(TerrainColumn::x)
                        .thenComparingInt(TerrainColumn::z));
        var buildings = new ArrayList<SettlementStructure>();
        var plots = new LinkedHashMap<SettlementLayout.PlotId, SettlementLayout.Plot>();
        // The farm is placed last: only then is it known where the town ends.
        if (farmstead.isPresent()) requests = java.util.stream.Stream.concat(requests.stream().filter(value -> value.function() != StructureKind.FARM),
                requests.stream().filter(value -> value.function() == StructureKind.FARM)).toList();
        for (var request : requests) {
            if (farmstead.isPresent() && request.function() == StructureKind.FARM
                    && placeFarm(request, settlementId, center, terrain, world, farmstead.orElseThrow(), buildings, plots, road, Optional.empty(), List.of())) continue;
            SettlementStructure chosen = null;
            SurfaceAnchor access = null;
            BuildingVolume parcel = null;
            for (var point : ordered) {
                if (chosen != null) break;
                for (var facing :
                        List.of(
                                FacilityFacing.NORTH,
                                FacilityFacing.SOUTH,
                                FacilityFacing.WEST,
                                FacilityFacing.EAST)) {
                    // Face the street; the whole parcel and its service yard lie beyond its curb.
                    var def =
                            BuildingCatalog.standard()
                                    .require(request.content(), request.function());
                    var relative =
                            def.placement(new BlockPosition(0, 0, 0), facing).volume(def.parcel());
                    int projection =
                            Math.max(
                                    Math.max(
                                            relative.min().x() * facing.x(),
                                            (relative.max().x() - 1) * facing.x()),
                                    Math.max(
                                            relative.min().z() * facing.z(),
                                            (relative.max().z() - 1) * facing.z()));
                    int distance = projection + half + policy.plotGap() + 1;
                    int x = center.x() + point.x() - facing.x() * distance,
                            z = center.z() + point.z() - facing.z() * distance;
                    var knownAnchor = BuildingSitePlanner.knownAnchor(terrain.survey(), def, x, z, facing);
                    if(knownAnchor.isEmpty())continue;
                    var anchor=knownAnchor.orElseThrow();
                    var candidate =
                            new SettlementStructure(
                                    request.buildingId(),
                                    settlementId,
                                    request.function(),
                                    anchor,
                                    facing,
                                    request.content());
                    var bounds = candidate.placement().volume(def.parcel());
                    if (!world.contains(bounds.min())
                            || !world.contains(bounds.max().offset(-1, 0, -1))) continue;
                    if (plots.values().stream()
                            .anyMatch(p -> SettlementLayout.horizontalOverlap(p.bounds(), bounds)))
                        continue;
                    if (road.stream()
                            .anyMatch(
                                    p ->
                                            p.x() >= bounds.min().x()
                                                    && p.x() < bounds.max().x()
                                                    && p.z() >= bounds.min().z()
                                                    && p.z() < bounds.max().z())) continue;
                    // Discovery may reject this candidate without granting unknown geometry.
                    // A pending parcel is not a fatal failure of every other candidate.
                    try { if (!levelFootprint(terrain, candidate)) continue; }
                    catch (BuildingSitePlan.GeometryPending unknownParcel) { continue; }
                    var street =
                            SurfaceAnchor.at(
                                    center.x() + point.x(),
                                    terrain.supportYAt(
                                            center.x() + point.x(), center.z() + point.z()),
                                    center.z() + point.z());
                    var frontage = frontageCells(candidate, street, terrain);
                    if (frontage.stream()
                            .anyMatch(
                                    p ->
                                            plots.values().stream()
                                                    .anyMatch(plot -> plot.bounds().contains(p))))
                        continue;
                    var candidateBuildings=new ArrayList<>(buildings);candidateBuildings.add(candidate);
                    try {
                        var checked=new LinkedHashSet<BlockPosition>();
                        for(var pointOnFrontage:frontage)addConnector(checked,candidateBuildings,candidate,pointOnFrontage);
                        var proposal=new LinkedHashSet<>(road);proposal.addAll(frontage);
                        if(!new SettlementPavingGeometry(terrain,world,candidateBuildings,proposal).joins(frontage,road))continue;
                    } catch(IllegalArgumentException obstructedFrontage) { continue; }
                    chosen = candidate;
                    parcel = bounds;
                    access = street;
                    break;
                }
            }
            if (chosen == null)
                throw new IllegalArgumentException("no buildable plot for " + request.buildingId());
            buildings.add(chosen);
            var id =
                    new SettlementLayout.PlotId(
                            "plot:" + request.buildingId().value().replace(':', '-'));
            plots.put(id, new SettlementLayout.Plot(id, request.buildingId(), parcel, access));
            road.addAll(frontageCells(chosen, access, terrain));
        }
        return connect(
                new Result(
                        buildings,
                        new SettlementLayout(settlementId, 1, scheme, style, plots, road, fronts)),
                terrain);
    }

    /** Admits a composed village on its prepared ground: the same frontage, paving and building checks as any layout. */
    static Result village(SubjectId settlementId, BuildingStyleId style, VillageFounding.Site site, TerrainSurfacePlan prepared, WorldBounds world,
            List<Request> requests, FarmsteadPlanner.Rules farmstead, Optional<SettlementStructure> farm) {
        var terrain = SettlementLayoutTerrain.observed(prepared);
        var road = new LinkedHashSet<BlockPosition>();
        for (var at : site.streets()) {
            var support = support(terrain, at);
            if (!world.contains(support)) throw new IllegalArgumentException("village street outside world");
            road.add(support);
        }
        var centre = support(terrain, site.centre());
        road.retainAll(new SettlementPavingGeometry(terrain, world, List.of(), road).component(centre));
        var fronts = new LinkedHashSet<SurfaceAnchor>();
        for (var way : List.of(site.main(), site.main().reversed()))
            way.stream().map(at -> support(terrain, at)).filter(road::contains).findFirst().map(SurfaceAnchor::new).ifPresent(fronts::add);
        if (fronts.isEmpty()) throw new IllegalArgumentException("village has no connected departure front");
        var buildings = new ArrayList<SettlementStructure>(); var plots = new LinkedHashMap<SettlementLayout.PlotId, SettlementLayout.Plot>();
        for (var place : site.places()) {
            var request = requests.get(place.request()); var def = BuildingCatalog.standard().require(request.content(), request.function());
            var anchor = BuildingSitePlanner.knownAnchor(terrain.survey(), def, place.anchor().x(), place.anchor().z(), place.facing())
                    .orElseThrow(() -> new IllegalArgumentException("village yard has unknown ground"));
            var building = new SettlementStructure(request.buildingId(), settlementId, request.function(), anchor, place.facing(), request.content());
            var bounds = building.placement().volume(def.parcel()); var street = new SurfaceAnchor(support(terrain, place.access()));
            if (!world.contains(bounds.min()) || !world.contains(bounds.max().offset(-1, 0, -1))) throw new IllegalArgumentException("village yard outside world");
            terrain.site(building); // names the reason when the ground does not take the building
            var frontage = frontageCells(building, street, terrain);
            buildings.add(building);
            var checked = new LinkedHashSet<BlockPosition>();
            for (var point : frontage) addConnector(checked, buildings, building, point);
            var proposal = new LinkedHashSet<>(road); proposal.addAll(frontage);
            if (!road.contains(street.support()) || !new SettlementPavingGeometry(terrain, world, buildings, proposal).joins(frontage, road))
                throw new IllegalArgumentException("no walkable way from the street to " + request.buildingId());
            var id = new SettlementLayout.PlotId("plot:" + request.buildingId().value().replace(':', '-'));
            plots.put(id, new SettlementLayout.Plot(id, request.buildingId(), bounds, street));
            road.addAll(frontage);
        }
        for (var request : requests) if (request.function() == StructureKind.FARM
                && !placeFarm(request, settlementId, centre, terrain, world, farmstead, buildings, plots, road, farm, site.main()))
            throw new IllegalArgumentException("no place for the farm of a village");
        return connect(new Result(buildings, new SettlementLayout(settlementId, 1, "village", style, plots, road, List.copyOf(fronts))), terrain);
    }
    private static BlockPosition support(SettlementLayoutTerrain terrain, TerrainColumn at) {
        return new BlockPosition(at.x(), terrain.supportYAt(at.x(), at.z()), at.z());
    }

    /** Take the cheapest place where the building fits and a walkable track joins its door to the streets. */
    private static boolean placeFarm(Request request, SubjectId settlementId, BlockPosition center, SettlementLayoutTerrain terrain, WorldBounds world,
            FarmsteadPlanner.Rules rules, List<SettlementStructure> buildings, Map<SettlementLayout.PlotId, SettlementLayout.Plot> plots, Set<BlockPosition> road, Optional<SettlementStructure> chosen, List<TerrainColumn> main) {
        var planner = new FarmsteadPlanner(terrain, plots.values().stream().map(SettlementLayout.Plot::bounds).toList(), center, rules, main);
        var def = BuildingCatalog.standard().require(request.content(), request.function());
        var streets = Set.copyOf(road);
        for (var place : chosen.map(farm -> List.of(new TerrainColumn(farm.anchor().x(), farm.anchor().z()))).orElseGet(planner::places)) {
            var facings = chosen.isPresent() ? List.of(chosen.orElseThrow().facing()) : Arrays.stream(FacilityFacing.values()).sorted(Comparator.comparingInt((FacilityFacing facing) ->
                    facing.x() * (place.x() - center.x()) + facing.z() * (place.z() - center.z())).thenComparing(Comparator.naturalOrder())).toList();
            for (var facing : facings) {
                var anchor = BuildingSitePlanner.knownAnchor(terrain.survey(), def, place.x(), place.z(), facing);
                if (anchor.isEmpty()) continue;
                var candidate = new SettlementStructure(request.buildingId(), settlementId, request.function(), anchor.orElseThrow(), facing, request.content());
                var bounds = candidate.placement().volume(def.parcel());
                if (!world.contains(bounds.min()) || !world.contains(bounds.max().offset(-1, 0, -1)) || !planner.outside(bounds)
                        || streets.stream().anyMatch(p -> p.x() >= bounds.min().x() && p.x() < bounds.max().x()
                                && p.z() >= bounds.min().z() && p.z() < bounds.max().z())) continue;
                try {
                    if (!levelFootprint(terrain, candidate)) continue;
                    var door = candidate.placement().support(def.primaryEntranceDefinition().supports().getFirst());
                    var trail = planner.trail(door.support(), streets);
                    if (trail.isEmpty()) continue;
                    var frontage = new LinkedHashSet<>(frontageCells(candidate, door, terrain));
                    var columns = frontage.stream().map(p -> new TerrainColumn(p.x(), p.z())).collect(java.util.stream.Collectors.toSet());
                    trail.orElseThrow().stream().filter(p -> !columns.contains(new TerrainColumn(p.x(), p.z()))).forEach(frontage::add);
                    var candidates = new ArrayList<>(buildings); candidates.add(candidate);
                    var checked = new LinkedHashSet<BlockPosition>();
                    for (var point : frontage) addConnector(checked, candidates, candidate, point);
                    var proposal = new LinkedHashSet<>(road); proposal.addAll(frontage);
                    if (!new SettlementPavingGeometry(terrain, world, candidates, proposal).joins(frontage, streets)) continue;
                    var id = new SettlementLayout.PlotId("plot:" + request.buildingId().value().replace(':', '-'));
                    plots.put(id, new SettlementLayout.Plot(id, request.buildingId(), bounds, door));
                    buildings.add(candidate); road.addAll(frontage);
                    return true;
                } catch (IllegalArgumentException unsuitable) { /* The next place may be drier, flatter or better connected. */ }
            }
        }
        return false;
    }

    public static Result connect(Result plan, TerrainSurfacePlan terrain) {
        return connect(plan,SettlementLayoutTerrain.observed(terrain));
    }
    private static Result connect(Result plan, SettlementLayoutTerrain terrain) {
        var road = new LinkedHashSet<>(plan.layout().paving());
        var buildings = plan.buildings();
        var plots = plan.layout().plots();
        // Connect every explicit public entrance to its retained street frontage. A connector
        // never routes through a neighbouring plot or grants clearance through building fabric.
        for (var building : buildings) {
            var plot =
                    plots.values().stream()
                            .filter(p -> p.buildingId().equals(building.id()))
                            .findFirst()
                            .orElseThrow();
            for (var p : frontageCells(building, plot.streetAccess(), terrain))
                addConnector(road, buildings, building, p);
        }

        var layout = plan.layout();
        return new Result(
                buildings,
                new SettlementLayout(
                        layout.settlementId(),
                        layout.revision(),
                        layout.scheme(),
                        layout.style(),
                        plots,
                        road,
                        layout.extensionFronts()));
    }

    private static Set<BlockPosition> frontageCells(
            SettlementStructure building, SurfaceAnchor street, SettlementLayoutTerrain terrain) {
        var result = new LinkedHashSet<BlockPosition>();
        var end = street.support();
        for (var passage : building.definition().passages().values()) {
            if (passage.from().kind() != BuildingDefinition.EndpointKind.EXTERIOR
                    || !passage.publicAccess()) continue;
            var supports = passage.supports().stream().map(building.placement()::world).toList();
            result.addAll(supports.subList(0, passage.thresholdIndex()));
            var p = supports.getFirst();
            for (int guard = 0; !p.equals(end); guard++) {
                if (guard > 256)
                    throw new IllegalArgumentException("building frontage connector exceeds bound");
                result.add(p);
                int x = p.x(), z = p.z();
                if (building.facing().x() != 0) {
                    if (x != end.x()) x += Integer.signum(end.x() - x);
                    else z += Integer.signum(end.z() - z);
                } else {
                    if (z != end.z()) z += Integer.signum(end.z() - z);
                    else x += Integer.signum(end.x() - x);
                }
                p = new BlockPosition(x, terrain.supportYAt(x, z), z);
            }
            result.add(end);
        }
        return Set.copyOf(result);
    }

    static boolean levelFootprint(TerrainSurfacePlan terrain,SettlementStructure building) {
        return levelFootprint(SettlementLayoutTerrain.observed(terrain),building);
    }
    private static boolean levelFootprint(SettlementLayoutTerrain terrain,SettlementStructure building) {
        try { terrain.site(building); return true; }
        catch (BuildingSitePlan.GeometryPending pending) { throw pending; }
        catch (IllegalArgumentException unsuitable) { return false; }
    }

    private static void addConnector(
            Set<BlockPosition> road,
            List<SettlementStructure> buildings,
            SettlementStructure owner,
            BlockPosition p) {
        for (var building : buildings) {
            if (!building.id().equals(owner.id())
                    && building.placement().volume(building.definition().parcel()).contains(p))
                throw new IllegalArgumentException("frontage crosses neighbouring plot");
            var blocks = BuildingSpatialPlan.of(building).blocks();
            for (int h = 1; h <= 2; h++) {
                var cell = blocks.get(p.offset(0, h, 0));
                if (cell != null && !cell.material().emptySpace()
                        && !cell.position()
                                .equals(
                                        BuildingSpatialPlan.of(owner)
                                                .primaryEntrance()
                                                .thresholdSurface()
                                                .support()
                                                .offset(0, h, 0)))
                    throw new IllegalArgumentException(
                            "frontage is obstructed at " + p + " by " + building.id()
                                    + " local " + building.placement().local(cell.position())
                                    + " material " + cell.material());
            }
        }
        road.add(p);
    }

    private static void line(Set<TerrainColumn> points, int x, int z, int endX, int endZ) {
        while (true) {
            points.add(new TerrainColumn(x, z));
            if (x == endX && z == endZ) break;
            if (x != endX) x += Integer.signum(endX - x);
            else z += Integer.signum(endZ - z);
        }
    }

    private SettlementLayoutPlanner() {}
}
