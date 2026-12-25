package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Pure immutable source-site geometry derived from the stable fresh-world bootstrap. */
public final class FrontierResourceSitePlan {
    /** Leaves a two-cell field edge clear of the Farm shell and the three-wide public route. */
    private static final int FIELD_CLEARANCE = 2;
    /**
     * Resource-site geometry is a pure function of an immutable fresh-world bootstrap.
     *
     * <p>Complete canonical validation may need that geometry on every accepted event. Keeping
     * it in a bounded exact-bootstrap cache avoids reconstructing the same twelve 64-cell field
     * plans without walking the full value graph on every HOT/COLD lookup. A bootstrap is also
     * the owner of its surveyed coordinate frame: test/runtime adapters can construct a
     * translated bootstrap with the same world identity. Sharing a plan across those distinct
     * immutable owners would retain foreign field coordinates. The returned value is immutable
     * and the cache is never canonical world state.</p>
     */
    private static final int MAX_CACHED_BOOTSTRAPS = 64;
    private static final Map<FrontierBootstrap, Map<SubjectId, ResourceSite>> BY_BOOTSTRAP =
            Collections.synchronizedMap(new IdentityHashMap<>());

    private FrontierResourceSitePlan() { }

    public static Map<SubjectId, ResourceSite> compile(FrontierBootstrap bootstrap) {
        Objects.requireNonNull(bootstrap, "bootstrap");
        synchronized (BY_BOOTSTRAP) {
            Map<SubjectId, ResourceSite> cached = BY_BOOTSTRAP.get(bootstrap);
            if (cached != null) return cached;
            // Derived plans have no lifecycle authority. A bounded eviction only rebuilds pure
            // geometry for an exact owner; it must never redirect another coordinate frame.
            if (BY_BOOTSTRAP.size() >= MAX_CACHED_BOOTSTRAPS) BY_BOOTSTRAP.clear();
            Map<SubjectId, ResourceSite> compiled = compileFresh(bootstrap);
            BY_BOOTSTRAP.put(bootstrap, compiled);
            return compiled;
        }
    }

    private static final Map<io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.Worksites,
            java.util.function.Function<FrontierBootstrap,Map<SubjectId,ResourceSite>>> INITIAL_SITES = Map.of(
            io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.Worksites.AUTHORED_GRAYBOX, FrontierResourceSitePlan::compileAuthored,
            io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT, bootstrap -> {
                if(!bootstrap.initialFieldLayouts().isEmpty())throw new IllegalArgumentException("economic field genesis cannot admit authored starter fields");
                return Map.of();
            });
    static {
        if(!INITIAL_SITES.keySet().equals(java.util.EnumSet.allOf(io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.Worksites.class)))
            throw new ExceptionInInitializerError("incomplete initial field owner registry");
    }
    private static Map<SubjectId, ResourceSite> compileFresh(FrontierBootstrap bootstrap) {
        return INITIAL_SITES.get(bootstrap.ruleset().genesis().worksites()).apply(bootstrap);
    }
    private static Map<SubjectId, ResourceSite> compileAuthored(FrontierBootstrap bootstrap) {
        Map<SubjectId, ResourceSite> sites = new LinkedHashMap<>();
        Set<BlockPosition> occupied = immutableReservations(bootstrap);
        var extractiveHomes = java.util.Set.copyOf(GrayboxQuarryPlan.producerSettlements(bootstrap));
        for (Settlement settlement : bootstrap.settlements()) for (var policy : bootstrap.ruleset().fields().crops()) {
            SettlementStructure farm = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.FARM).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("settlement lacks a farm: " + settlement.id().value()));
            String suffix = settlement.id().value().substring("settlement:".length()); SubjectId id = new SubjectId("site:" + suffix + "-" + policy.kind().crop().id().split(":", 2)[1] + "-field");
            ResourceFieldLayout authored = bootstrap.initialFieldLayouts().get(id);
            int side = extractiveHomes.contains(settlement) ? policy.extractiveSide()
                    : policy.ordinarySide();
            ResourceSite site = authored == null ? availableField(bootstrap, id, settlement, farm, occupied, side, policy.kind())
                    : new ResourceSite(id, settlement.id(), farm.id(), policy.kind(), authored);
            if (site.layout().cells().isEmpty() || site.managedSlots().stream().anyMatch(slot -> !bootstrap.bounds().contains(slot)
                    || occupied.contains(slot)) || site.layout().cells().stream().anyMatch(cell ->
                    !bootstrap.bounds().contains(cell.workstation().support())))
                throw new IllegalArgumentException("resource site has an out-of-bounds or occupied initial layout: " + id.value());
            if (sites.put(id, site) != null) throw new IllegalArgumentException("duplicate resource site: " + id.value());
            occupied.addAll(site.managedSlots());
        }
        if (!sites.keySet().containsAll(bootstrap.initialFieldLayouts().keySet()))
            throw new IllegalArgumentException("initial field layout manifest names an unknown site");
        return Map.copyOf(sites);
    }

    /**
     * Resource sites are independently materialized, but must never claim another immutable
     * plan's cell. This is the bootstrap-only dependency set (not {@link FrontierGrayboxPlan}):
     * the latter needs a full initial state, whose resource lifecycle intentionally depends on
     * this compiler. Keeping the dependency one-way preserves fresh-world construction while
     * using the same owning geometry compilers as the structural baseline.
     */
    private static Set<BlockPosition> immutableReservations(FrontierBootstrap bootstrap) {
        Set<BlockPosition> reserved = new LinkedHashSet<>();
        FrontierRouteNetwork.RouteFootprint routes = FrontierRouteNetwork.footprint(bootstrap, RouteTopology.initial());
        reserved.addAll(routes.foundationCells());
        reserved.addAll(routes.surfaceCells());
        reserved.addAll(FrontierGrayboxPlan.intactOrganOccupancy(bootstrap.hive().organs()));
        for (Settlement settlement : bootstrap.settlements()) {
            reserved.addAll(FrontierSettlementActorSlots.intactStructureOccupancy(bootstrap.terrain(), settlement.structures()));
            SettlementResidentIngressPlan.Plan ingress = SettlementResidentIngressPlan.compile(bootstrap.bounds(), bootstrap.terrain(), settlement,
                    SettlementBeds.declaredCapacity(settlement));
            reserved.addAll(ingress.foundationCells());
            ingress.ownedSurfaces().forEach(surface -> reserved.add(surface.support()));
            reserved.addAll(SettlementLocalCirculation.foundationCells(bootstrap.terrain(), settlement));
            reserved.addAll(SettlementLocalCirculation.surfaceCells(settlement));
        }
        return reserved;
    }

    private static ResourceSite availableField(FrontierBootstrap bootstrap, SubjectId id, Settlement settlement, SettlementStructure farm,
                                               Set<BlockPosition> occupied, int fieldSide, ResourceSiteKind kind) {
        var bounds = bootstrap.bounds();
        // Content varies distance independently of settlement worker/route authority.
        int extent=settlement.layout().plots().values().stream().mapToInt(plot->Math.max(
                Math.max(Math.abs(plot.bounds().min().x()-settlement.anchor().x()),Math.abs(plot.bounds().max().x()-settlement.anchor().x())),
                Math.max(Math.abs(plot.bounds().min().z()-settlement.anchor().z()),Math.abs(plot.bounds().max().z()-settlement.anchor().z())))).max().orElseThrow();
        int distance=extent+FIELD_CLEARANCE+(bootstrap.ruleset().worldLayout().productionSites()==FrontierWorldLayout.ProductionSites.DISPERSED
                ? 24+Math.floorMod(Objects.hash(bootstrap.seed(),settlement.id()),4)*24:0);
        for(var proposal:ExteriorLandCandidates.around(settlement.anchor(),distance,fieldSide+FIELD_CLEARANCE*2,candidateSides(farm.facing()))) {
            var side=proposal.facing();var anchor=proposal.anchor();
            var frame = new SettlementStructure(farm.id(), farm.settlementId(), farm.kind(), anchor, farm.facing(), farm.building());
            var footprint = cropSlots(frame, side, fieldSide).stream().map(crop -> new BlockPosition(crop.x(),
                    bootstrap.terrain().supportYAt(crop.x(), crop.z()) + 1, crop.z())).toList();
            var layout = fieldSide == 8 && bootstrap.ruleset().worldLayout().productionSites() == FrontierWorldLayout.ProductionSites.ADJACENT
                    ? initialGrayboxLayout(footprint) : initialLargeGrayboxLayout(footprint);
            ResourceSite candidate = new ResourceSite(id, settlement.id(), farm.id(), kind, layout);
            if (candidate.managedSlots().stream().allMatch(bounds::contains) && candidate.managedSlots().stream().noneMatch(occupied::contains)) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("resource site has no clear bounded field side for " + farm.id().value());
    }

    /** Explicit small authored layout used by existing isolated fixtures, not the default producer. */
    public static ResourceFieldLayout initialGrayboxLayout(List<BlockPosition> crops) {
        if (crops.size() != 64) throw new IllegalArgumentException("small authored graybox requires its 8x8 layout");
        int minX = crops.stream().mapToInt(BlockPosition::x).min().orElseThrow();
        int maxX = crops.stream().mapToInt(BlockPosition::x).max().orElseThrow();
        int minZ = crops.stream().mapToInt(BlockPosition::z).min().orElseThrow();
        int maxZ = crops.stream().mapToInt(BlockPosition::z).max().orElseThrow();
        int soilY = crops.getFirst().y() - 1;
        if (maxX - minX != 7 || maxZ - minZ != 7
                || crops.stream().anyMatch(crop -> crop.y() != soilY + 1))
            throw new IllegalArgumentException("small graybox field has an unexpected footprint");
        var cells = new java.util.ArrayList<ResourceFieldLayout.Cell>(crops.size());
        for (int index = 0; index < crops.size(); index++) {
            var soil = new SurfaceAnchor(crops.get(index).offset(0, -1, 0));
            cells.add(new ResourceFieldLayout.Cell(new ResourceFieldLayout.CellId(index + 1L), crops.get(index), soil, soil));
        }
        return new ResourceFieldLayout(1L, crops.size() + 1L, cells, List.of());
    }

    /** Managed agriculture has no irrigation requirement or generated water works. */
    private static ResourceFieldLayout initialLargeGrayboxLayout(List<BlockPosition> footprint) {
        var cells = new java.util.ArrayList<ResourceFieldLayout.Cell>();
        for (BlockPosition crop : footprint) {
            var soil = new SurfaceAnchor(crop.offset(0, -1, 0));
            cells.add(new ResourceFieldLayout.Cell(
                    new ResourceFieldLayout.CellId(cells.size() + 1L), crop, soil, soil));
        }
        return new ResourceFieldLayout(1L, cells.size() + 1L, cells, List.of());
    }

    /**
     * A farm's exterior orientation is the stable local reference. Prefer the production side
     * opposite its entrance, then turn around the same local frame; a fresh-world compiler must
     * not assume a global east-side field or overwrite a later pedestrian/terrain plan.
     */
    private static List<FacilityFacing> candidateSides(FacilityFacing facing) {
        return switch (facing) {
            case NORTH -> List.of(FacilityFacing.SOUTH, FacilityFacing.EAST, FacilityFacing.WEST, FacilityFacing.NORTH);
            case EAST -> List.of(FacilityFacing.WEST, FacilityFacing.NORTH, FacilityFacing.SOUTH, FacilityFacing.EAST);
            case SOUTH -> List.of(FacilityFacing.NORTH, FacilityFacing.WEST, FacilityFacing.EAST, FacilityFacing.SOUTH);
            case WEST -> List.of(FacilityFacing.EAST, FacilityFacing.SOUTH, FacilityFacing.NORTH, FacilityFacing.WEST);
        };
    }

    private static List<BlockPosition> cropSlots(SettlementStructure farm, FacilityFacing side, int FIELD_SIDE) {
        java.util.ArrayList<BlockPosition> slots = new java.util.ArrayList<>(FIELD_SIDE * FIELD_SIDE);
        int halfWidth = SettlementStructureFootprint.width(farm.kind()) / 2;
        int halfDepth = SettlementStructureFootprint.depth(farm.kind()) / 2;
        int minX;
        int minZ;
        if (side.x() > 0) {
            minX = farm.anchor().x() + halfWidth + FIELD_CLEARANCE + 1;
            minZ = farm.anchor().z() - FIELD_SIDE / 2 + 1;
        } else if (side.x() < 0) {
            minX = farm.anchor().x() - halfWidth - FIELD_CLEARANCE - FIELD_SIDE;
            minZ = farm.anchor().z() - FIELD_SIDE / 2 + 1;
        } else if (side.z() > 0) {
            minX = farm.anchor().x() - FIELD_SIDE / 2 + 1;
            minZ = farm.anchor().z() + halfDepth + FIELD_CLEARANCE + 1;
        } else {
            minX = farm.anchor().x() - FIELD_SIDE / 2 + 1;
            minZ = farm.anchor().z() - halfDepth - FIELD_CLEARANCE - FIELD_SIDE;
        }
        for (int x = minX; x < minX + FIELD_SIDE; x++) {
            // Stable declaration order only; spatial selection and the shared navigator
            // own work targets and movement independently of this list order.
            int startZ = (x - minX) % 2 == 0 ? minZ : minZ + FIELD_SIDE - 1;
            int endZ = (x - minX) % 2 == 0 ? minZ + FIELD_SIDE : minZ - 1;
            int step = (x - minX) % 2 == 0 ? 1 : -1;
            for (int z = startZ; z != endZ; z += step) slots.add(new BlockPosition(x, farm.anchor().y(), z));
        }
        return List.copyOf(slots);
    }
}
