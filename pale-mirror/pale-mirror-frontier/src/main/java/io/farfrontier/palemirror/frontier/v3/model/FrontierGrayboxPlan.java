package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.FixedRatio;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Deterministic v3 graybox plan derived only from canonical state.
 *
 * <p>It is an immutable desired projection, not materialization progress or a second world
 * state. NeoForge may only apply it to naturally loaded, unclaimed cells and records physical
 * drift separately.</p>
 */
public final class FrontierGrayboxPlan {
    // World-wide immutable declared fabric, indexed by region before HOT use.
    // The distant 4096x4096 profile has longer roads, not larger loaded scenes.
    // Native per-tick/region projection budgets are deliberately independent.
    private static final int MAX_CELLS = SimulationCapacity.MAX_SETTLEMENTS * 65_536;
    // Exact immutable organ declarations, not current damage or cocoon occupancy.
    // Keep the few recurring seed/expanded views without recompiling their cells
    // on every colony validation or navigation query. Failed derivations never enter.
    private static final Map<List<HiveOrgan>, Set<BlockPosition>> ORGAN_OCCUPANCY = new LinkedHashMap<>();
    /** Admission reads may only consume an already-published projection snapshot. */
    private static final ThreadLocal<Integer> STRUCTURAL_DERIVATION_FORBIDDEN = ThreadLocal.withInitial(() -> 0);
    private final Map<BlockPosition, GrayboxCell> cells;
    private final Map<InfectionCell, FixedRatio> infection;

    private FrontierGrayboxPlan(Map<BlockPosition, GrayboxCell> cells, Map<InfectionCell, FixedRatio> infection) {
        this.cells = io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockMap.copyOf(cells);
        this.infection = Map.copyOf(infection);
        if (cells.size() > MAX_CELLS) throw new IllegalArgumentException("graybox plan cell limit exceeded");
    }

    public static FrontierGrayboxPlan compile(FrontierWorldState state) {
        requireStructuralDerivationAllowed();
        return compile(state, true);
    }

    /**
     * Compiles the immutable structural baseline without applying the current physical-loss
     * mask.  The NeoForge projector retains this large plan across individual broken/repaired
     * cells and consults the exact canonical loss map immediately before projection.  This is
     * deliberately not a second desired-state authority: callers that present the plan to a
     * player must use {@link #compile(FrontierWorldState)}, which includes those losses.
     */
    public static FrontierGrayboxPlan compileStructuralBaseline(FrontierWorldState state) {
        requireStructuralDerivationAllowed();
        return compile(state, false);
    }

    /**
     * Immutable world-wide baseline used by the physical projector.  Active engineering
     * staging is deliberately excluded: it is a small current overlay whose progress changes
     * far more often than settlement, hive, or route topology.  Recompiling this complete map
     * for each one-cell worksite transition made ordinary COLD work able to monopolize a server
     * turn.  The projector owns the corresponding bounded overlay refresh.
     */
    public static FrontierGrayboxPlan compileStableStructuralBaseline(FrontierWorldState state) {
        requireStructuralDerivationAllowed();
        return compile(state, false, false, false);
    }

    /** Initial settlement fabric only. No runtime jobs, losses, inventory or growing overlays. */
    public static FrontierGrayboxPlan compileInitialSettlementFabric(FrontierBootstrap bootstrap) {
        requireStructuralDerivationAllowed();
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        bootstrap.settlements().forEach(settlement -> settlement.structures().forEach(structure ->
                addStructure(cells, bootstrap.terrain(), structure, StructureCondition.INTACT)));
        addRoutes(cells, bootstrap, RouteTopology.initial());
        // Initial installed sources are part of the same pre-runtime native
        // manifest. Merely declaring their inventories cannot create a machine
        // later when an already exposed chunk is loaded.
        for (var home : bootstrap.settlements()) for (var facility : home.structures()) {
            if (!ProductionFacilityLayout.supports(facility.kind())) continue;
            for (var station : ProductionFacilityLayout.stations(facility)) {
                var point = station.socketSurface().support().offset(0, 1, 0); var prior = cells.get(point);
                if (prior != null && (!prior.ownerId().equals(facility.id()) || !prior.material().emptySpace()))
                    throw new IllegalArgumentException("initial equipment overlaps occupied fabric at " + point);
                var equipment = bootstrap.ruleset().production().requireEquipment(station.equipmentType());
                cells.put(point, new GrayboxCell(point, new PhysicalDeltaSemanticTarget(PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE, facility.id()),
                        new StructureMaterial.Authored(ProductionEquipment.installation(station.equipmentType(), station.facing()), equipment.portableItemKind()), GrayboxSemanticPart.INSTALLED_EQUIPMENT));
            }
        }
        return new FrontierGrayboxPlan(cells, Map.of());
    }

    /**
     * The growing hive is an exact, small overlay over the immutable bootstrap silhouette.
     * A newly committed organ must become materializable immediately, but it must not force the
     * projector to rebuild and sort the whole settlement/route world on one server turn.
     */
    public static FrontierGrayboxPlan compileDynamicHiveOverlay(FrontierWorldState state) {
        requireStructuralDerivationAllowed();
        Objects.requireNonNull(state, "dynamic hive overlay state");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        state.hiveColony().addedOrgans().values().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        addOccupiedCocoons(cells, state.bootstrap(), state.hiveColony());
        return new FrontierGrayboxPlan(cells, Map.of());
    }

    /** Recombines the retained baseline and one current dynamic hive overlay without deriving either. */
    public static FrontierGrayboxPlan withDynamicHiveOverlay(FrontierGrayboxPlan baseline, FrontierGrayboxPlan overlay) {
        Objects.requireNonNull(baseline, "structural baseline"); Objects.requireNonNull(overlay, "dynamic hive overlay");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>(baseline.cells);
        cells.putAll(overlay.cells);
        return new FrontierGrayboxPlan(cells, baseline.infection);
    }

    private static FrontierGrayboxPlan compile(FrontierWorldState state, boolean applyPhysicalLossMask) {
        return compile(state, applyPhysicalLossMask, true, true);
    }

    private static FrontierGrayboxPlan compile(FrontierWorldState state, boolean applyPhysicalLossMask, boolean includeWorksiteStaging) {
        return compile(state, applyPhysicalLossMask, includeWorksiteStaging, true);
    }

    private static FrontierGrayboxPlan compile(FrontierWorldState state, boolean applyPhysicalLossMask, boolean includeWorksiteStaging,
                                               boolean includeDynamicHive) {
        Objects.requireNonNull(state, "state");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        state.bootstrap().settlements().forEach(settlement -> settlement.structures().forEach(structure ->
                addStructure(cells, state.bootstrap().terrain(), structure, state.structureConditions().get(structure.id()))));
        state.bootstrap().hive().organs().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        if (includeDynamicHive) {
            state.hiveColony().addedOrgans().values().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
            addOccupiedCocoons(cells, state.bootstrap(), state.hiveColony());
        }
        addRoutes(cells, state.bootstrap(), state.routeTopology());
        if (includeWorksiteStaging) addActiveWorksiteStaging(cells, state);
        // Physical deltas are canonical aftermath, not executor-local provenance.  Once an
        // observed cell is gone, desired-state projection must not ask a later loaded chunk to
        // recreate it, including after the SavedData ledger has been compacted or lost.
        if (applyPhysicalLossMask) state.physicalDeltas().keySet().forEach(cells::remove);
        Map<InfectionCell, FixedRatio> infection = state.infection().entrySet().stream()
                .filter(entry -> entry.getValue().value().raw() > 0L)
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
        return new FrontierGrayboxPlan(cells, infection);
    }

    public Map<BlockPosition, GrayboxCell> cells() { return cells; }
    /** Sparse source cells; the dedicated overlay projects one owned marker for each loaded 4×4 cell. */
    public Map<InfectionCell, FixedRatio> infection() { return infection; }

    /**
     * Exact immutable inputs for the static structural baseline, deliberately excluding moving
     * actors, inventory, active operations, infection and individual physical losses. Those
     * domains have independent executors (or, for loss, a per-cell canonical mask) and must not
     * make an unchanged settlement/hive/route silhouette allocate a new full graybox plan. The
     * inputs are already immutable canonical values; this value object retains references only
     * for read-only equality at the NeoForge projection boundary.
     */
    public static StructuralInput structuralInput(FrontierWorldState state) {
        requireStructuralDerivationAllowed();
        Objects.requireNonNull(state, "structural projection state");
        return new StructuralInput(state.bootstrap(), state.structureConditions(), state.hiveColony().addedOrgans(),
                state.hiveColony().bioformLifecycles(), retainedCocoonLifecycles(state.hiveColony()), state.routeTopology(),
                state.routeConstructions(), activeWorksiteStaging(state));
    }

    /**
     * Binds a read boundary which must not derive global geometry.  Projection admission uses
     * this around its provider acquisition, making an accidental compiler/structural-input
     * fallback fail closed instead of silently moving work before its first point query.
     */
    public static <T> T withoutStructuralDerivation(Supplier<T> read) {
        Objects.requireNonNull(read, "projection read");
        int previous = STRUCTURAL_DERIVATION_FORBIDDEN.get();
        STRUCTURAL_DERIVATION_FORBIDDEN.set(previous + 1);
        try { return read.get(); }
        finally {
            if (previous == 0) STRUCTURAL_DERIVATION_FORBIDDEN.remove();
            else STRUCTURAL_DERIVATION_FORBIDDEN.set(previous);
        }
    }

    private static void requireStructuralDerivationAllowed() {
        if (STRUCTURAL_DERIVATION_FORBIDDEN.get() != 0) {
            throw new StructuralDerivationForbiddenException();
        }
    }

    /** Controlled fail-closed signal for a projection admission read boundary. */
    public static final class StructuralDerivationForbiddenException extends IllegalStateException {
        private StructuralDerivationForbiddenException() {
            super("projection admission may not derive structural geometry");
        }
    }

    private static Map<SubjectId, BioformLifecycle> retainedCocoonLifecycles(HiveColony colony) {
        return colony.bioformLifecycles().entrySet().stream()
                .filter(entry -> entry.getValue().phase().occupiesCocoon() || entry.getValue().phase() == BioformLifecyclePhase.WAKING)
                .collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
    }

    public static final class StructuralInput {
        private final FrontierBootstrap bootstrap;
        private final Map<SubjectId, StructureCondition> structureConditions;
        private final Map<SubjectId, HiveOrgan> addedOrgans;
        private final Map<SubjectId, BioformLifecycle> bioformLifecycles;
        private final Map<SubjectId, BioformLifecycle> retainedCocoonLifecycles;
        private final RouteTopology routeTopology;
        private final Map<SubjectId, RouteConstruction> routeConstructions;
        private final Map<SubjectId, java.util.List<BlockPosition>> activeWorksiteStaging;

        private StructuralInput(FrontierBootstrap bootstrap, Map<SubjectId, StructureCondition> structureConditions,
                                Map<SubjectId, HiveOrgan> addedOrgans, Map<SubjectId, BioformLifecycle> bioformLifecycles,
                                Map<SubjectId, BioformLifecycle> retainedCocoonLifecycles, RouteTopology routeTopology,
                                Map<SubjectId, RouteConstruction> routeConstructions,
                                Map<SubjectId, java.util.List<BlockPosition>> activeWorksiteStaging) {
            this.bootstrap = bootstrap;
            this.structureConditions = structureConditions;
            this.addedOrgans = addedOrgans;
            this.bioformLifecycles = bioformLifecycles;
            this.retainedCocoonLifecycles = retainedCocoonLifecycles;
            this.routeTopology = routeTopology;
            this.routeConstructions = routeConstructions;
            this.activeWorksiteStaging = activeWorksiteStaging;
        }

        /**
         * Projection admission may ask only whether the immutable contributors retained by this
         * cursor are still the current ones.  This is deliberately reference identity, not
         * value equality: equality of a lifecycle or route map would enumerate the whole
         * contributor before a single point query.  Canonical transitions retain untouched
         * immutable indexes, so an unrelated replacement stays compatible in a fixed number of
         * checks while any replaced contributor is fenced until the projector refreshes. The
         * projector may then perform the one detailed structural comparison below and retain its
         * plan when the changed contributor has no structural effect.
         */
        public boolean matches(FrontierWorldState state) {
            Objects.requireNonNull(state, "structural projection state");
            return bootstrap == state.bootstrap()
                    && structureConditions == state.structureConditions()
                    && addedOrgans == state.hiveColony().addedOrgans()
                    && bioformLifecycles == state.hiveColony().bioformLifecycles()
                    && routeTopology == state.routeTopology()
                    && routeConstructions == state.routeConstructions();
        }

        /**
         * True when the retained settlement/route/hive-bootstrap baseline remains valid.
         * Dynamic organs and cocoons have their own projection overlay and must not force the
         * complete world cursor through its structural compiler.
         */
        public boolean matchesStableBaseline(StructuralInput other) {
            Objects.requireNonNull(other, "structural input");
            return bootstrap.equals(other.bootstrap) && structureConditions.equals(other.structureConditions)
                    && routeTopology.equals(other.routeTopology);
        }

        /** True when the separately materialized hive overlay can be retained. */
        public boolean matchesDynamicHiveOverlay(StructuralInput other) {
            Objects.requireNonNull(other, "structural input");
            return addedOrgans.equals(other.addedOrgans) && retainedCocoonLifecycles.equals(other.retainedCocoonLifecycles);
        }

        /**
         * A bounded diagnostic classification for the exceptional baseline replacement path.
         * It deliberately compares only the five contributors that can alter the retained
         * baseline; the high-frequency worksite overlay has its own replacement path.  This is
         * not an admission predicate and must not become another structural derivation.
         */
        public String stableBaselineDifference(StructuralInput other) {
            Objects.requireNonNull(other, "structural input");
            if (!bootstrap.equals(other.bootstrap)) return "BOOTSTRAP";
            if (!structureConditions.equals(other.structureConditions)) return "STRUCTURE_CONDITION";
            if (!addedOrgans.equals(other.addedOrgans)) return "ADDED_ORGAN";
            if (!retainedCocoonLifecycles.equals(other.retainedCocoonLifecycles)) return "RETAINED_COCOON_LIFECYCLE";
            if (!routeTopology.equals(other.routeTopology)) return "ROUTE_TOPOLOGY";
            return "NONE";
        }

        /** Exact owned worksite cells; this is a small overlay, not a global plan input. */
        public Map<SubjectId, java.util.List<BlockPosition>> activeWorksiteStaging() { return activeWorksiteStaging; }

        @Override public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof StructuralInput input)) return false;
            return bootstrap.equals(input.bootstrap) && structureConditions.equals(input.structureConditions)
                    && addedOrgans.equals(input.addedOrgans) && retainedCocoonLifecycles.equals(input.retainedCocoonLifecycles)
                    && routeTopology.equals(input.routeTopology)
                    && activeWorksiteStaging.equals(input.activeWorksiteStaging);
        }

        @Override public int hashCode() {
            return Objects.hash(bootstrap, structureConditions, addedOrgans, retainedCocoonLifecycles, routeTopology, activeWorksiteStaging);
        }
    }

    /**
     * Exact current semantic body occupancy for pure COLD route planners.  Visible route and
     * public-access cells are deliberate floor support, not body geometry: an actor standing on
     * either needs the two cells above it clear.  This avoids compiling the whole render plan
     * merely to answer that collision question while retaining the same structure, organ and
     * physical-loss rules.
     */
    static Set<BlockPosition> currentBodyGeometry(FrontierWorldState state) {
        Objects.requireNonNull(state, "body geometry state");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        state.bootstrap().settlements().forEach(settlement -> settlement.structures().forEach(structure ->
                addStructure(cells, state.bootstrap().terrain(), structure, state.structureConditions().get(structure.id()))));
        state.bootstrap().hive().organs().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        state.hiveColony().addedOrgans().values().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        addOccupiedCocoons(cells, state.bootstrap(), state.hiveColony());
        state.physicalDeltas().keySet().forEach(cells::remove);
        return cells.values().stream()
                .filter(cell -> !cell.material().emptySpace())
                .filter(cell -> cell.semanticPart() != GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE)
                .map(GrayboxCell::position)
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /**
     * Current object-owned cells for local presentation rules.
     *
     * <p>This deliberately excludes the world-wide route grid, worksite staging and infection
     * overlay.  Boards need to explain contamination on buildings and hive organs, not rebuild
     * every road in order to answer that local question.  The same structure and organ
     * compilers as graybox projection remain the sole definition of the included geometry.</p>
     */
    static Map<SubjectId, Set<BlockPosition>> currentObjectCellsByOwner(FrontierWorldState state) {
        Objects.requireNonNull(state, "state");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        state.bootstrap().settlements().forEach(settlement -> settlement.structures().forEach(structure ->
                addStructure(cells, state.bootstrap().terrain(), structure, state.structureConditions().get(structure.id()))));
        state.bootstrap().hive().organs().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        state.hiveColony().addedOrgans().values().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        state.physicalDeltas().keySet().forEach(cells::remove);
        Map<SubjectId, Set<BlockPosition>> byOwner = new LinkedHashMap<>();
        cells.values().forEach(cell -> byOwner.computeIfAbsent(cell.ownerId(), ignored -> new LinkedHashSet<>()).add(cell.position()));
        Map<SubjectId, Set<BlockPosition>> immutable = new LinkedHashMap<>();
        byOwner.forEach((owner, positions) -> immutable.put(owner, Set.copyOf(positions)));
        return Map.copyOf(immutable);
    }

    /** Stable settlement and bootstrap-hive object cells, excluding the expandable hive overlay. */
    static Map<SubjectId, Set<BlockPosition>> currentStableObjectCellsByOwner(FrontierWorldState state) {
        var values = new LinkedHashMap<SubjectId, Set<BlockPosition>>();
        stableObjectCellsByOwner(state).forEach((id, positions) -> values.put(id, positions.stream()
                .filter(position -> !state.physicalDeltas().containsKey(position)).collect(java.util.stream.Collectors.toUnmodifiableSet())));
        return Map.copyOf(values);
    }

    /** Condition-owned geometry before local observed scars; reusable by board renderers. */
    static Map<SubjectId, Set<BlockPosition>> stableObjectCellsByOwner(FrontierWorldState state) {
        Objects.requireNonNull(state, "state");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        state.bootstrap().settlements().forEach(settlement -> settlement.structures().forEach(structure ->
                addStructure(cells, state.bootstrap().terrain(), structure, state.structureConditions().get(structure.id()))));
        state.bootstrap().hive().organs().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        return objectCellsByOwner(cells);
    }

    /** Exact local footprint from the shared structure grammar, without world compilation. */
    static Set<BlockPosition> objectCells(TerrainSurfacePlan terrain, SettlementStructure structure, StructureCondition condition) {
        var positions = new LinkedHashSet<BlockPosition>();
        visitStructureCells(terrain, structure, condition, (position, part) -> { positions.add(position); return false; });
        return Set.copyOf(positions);
    }

    static Set<BlockPosition> objectCells(TerrainSurfacePlan terrain, HiveOrgan organ) {
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        addOrgan(cells, terrain, organ);
        return Set.copyOf(cells.keySet());
    }

    /**
     * The expandable hive's object cells are a bounded overlay.  Local presentation may use
     * this exact grammar when an added organ changes without rebuilding the settlement and
     * bootstrap-hive object index merely to answer its contamination readout.
     */
    static Map<SubjectId, Set<BlockPosition>> currentDynamicHiveObjectCellsByOwner(FrontierWorldState state) {
        Objects.requireNonNull(state, "state");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        state.hiveColony().addedOrgans().values().forEach(organ -> addOrgan(cells, state.bootstrap().terrain(), organ));
        state.physicalDeltas().keySet().forEach(cells::remove);
        return objectCellsByOwner(cells);
    }

    private static Map<SubjectId, Set<BlockPosition>> objectCellsByOwner(Map<BlockPosition, GrayboxCell> cells) {
        Map<SubjectId, Set<BlockPosition>> byOwner = new LinkedHashMap<>();
        cells.values().forEach(cell -> byOwner.computeIfAbsent(cell.ownerId(), ignored -> new LinkedHashSet<>()).add(cell.position()));
        Map<SubjectId, Set<BlockPosition>> immutable = new LinkedHashMap<>();
        byOwner.forEach((owner, positions) -> immutable.put(owner, Set.copyOf(positions)));
        return Map.copyOf(immutable);
    }

    /**
     * Tests whether one settlement's current semantic structures still touch a live infection
     * cell. Health reviews reuse the exact structure-cell grammar but never construct the
     * unrelated world plan or temporary GrayboxCell map on their recurring COLD path.
     */
    public static boolean settlementHasInfectionContact(FrontierWorldState state, Settlement settlement) {
        Objects.requireNonNull(state, "state"); Objects.requireNonNull(settlement, "settlement");
        if (state.infection().isEmpty()) return false;
        for (SettlementStructure structure : settlement.structures()) {
            StructureCondition condition = state.structureConditions().get(structure.id());
            Set<InfectionCell> candidates = infectedStructureCells(state, structure, condition);
            if (candidates.isEmpty()) continue;
            // Every non-destroyed structure has a semantic foundation at every footprint column.
            // With no aftermath, the small grid-cell candidate query is already an exact contact
            // answer; do not perform one sparse-map lookup for every wall and roof block.
            if (state.physicalDeltas().isEmpty()) return true;
            if (visitStructureCells(state.bootstrap().terrain(), structure, condition, (position, ignored) ->
                    candidates.contains(InfectionCell.at(position)) && !state.physicalDeltas().containsKey(position))) return true;
        }
        return false;
    }

    /**
     * Returns only live sparse infection cells that can geometrically intersect this structure.
     * The rectangle covers its complete foundation; Hall access cells are added separately
     * because they can extend beyond the box.  A physical aftermath still takes the exact
     * semantic-cell path above, so this is an index, never an approximate disease rule.
     */
    private static Set<InfectionCell> infectedStructureCells(FrontierWorldState state, SettlementStructure structure,
                                                              StructureCondition condition) {
        if (condition == StructureCondition.DESTROYED && structure.definition().representation()
                != io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED) return Set.of();
        var bounds = structure.placement().volume(structure.definition().fabric());
        int minX = bounds.min().x(), maxX = bounds.max().x()-1, minZ = bounds.min().z(), maxZ = bounds.max().z()-1;
        Set<InfectionCell> candidates = new LinkedHashSet<>();
        for (int x = Math.floorDiv(minX, InfectionCell.BLOCKS); x <= Math.floorDiv(maxX, InfectionCell.BLOCKS); x++) {
            for (int z = Math.floorDiv(minZ, InfectionCell.BLOCKS); z <= Math.floorDiv(maxZ, InfectionCell.BLOCKS); z++) {
                InfectionCell cell = new InfectionCell(x, z);
                if (state.infection().containsKey(cell)) candidates.add(cell);
            }
        }
        publicAccessSurfaces(structure).forEach(access -> {
            InfectionCell cell = InfectionCell.at(access.support());
            if (state.infection().containsKey(cell)) candidates.add(cell);
        });
        return candidates;
    }

    /** Every exterior semantic access floor is part of the same exact structure exposure model. */
    static List<SurfaceAnchor> publicAccessSurfaces(SettlementStructure structure) {
        if (structure.definition().representation() == io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED)
            return io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(structure).publicEntrances().stream()
                    .flatMap(port -> port.ingressSurfaces().stream()).distinct().toList();
        return switch (structure.kind()) {
            case HALL -> SettlementAccessPort.forHall(structure).ownedSurfaces();
            case DEPOT -> SettlementDepotServicePort.forDepot(structure).ownedAccessSurfaces();
            case WORKSHOP, SMELTERY, FORGE, WOODSHOP, TEXTILE_WORKSHOP -> SettlementWorkshopServicePort.forWorkshop(structure).ownedAccessSurfaces();
            case INFIRMARY -> SettlementInfirmaryTreatmentPort.forInfirmary(structure).ownedAccessSurfaces();
            default -> List.of();
        };
    }

    /** Deterministic inactive cells that an exact-material replacement project must build. */
    public static java.util.List<BlockPosition> routeConstructionCells(FrontierWorldState state, RouteConstruction project) {
        return FrontierRouteNetwork.constructionCells(state.bootstrap(), state.routeTopology(), project.settlementId(), project.waypoints());
    }

    /** Full intact geometry, used to validate observed damage after the desired silhouette changes. */
    public static GrayboxCell intactStructureCell(TerrainSurfacePlan terrain, SettlementStructure structure, BlockPosition position) {
        Objects.requireNonNull(terrain, "terrain"); Objects.requireNonNull(structure, "structure"); Objects.requireNonNull(position, "position");
        if (structure.definition().representation() == io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED) {
            var authored = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(structure).blocks().get(position);
            if (authored != null) return authored;
            var siteCell = io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSitePlan.compile(terrain, structure).preparation().get(position);
            if (siteCell != null) return siteCell;
            return SettlementStructureFootprint.foundationFill(terrain, structure).contains(position)
                    ? new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE, structure.id()),
                            SettlementStructureFootprint.foundationMaterial(), GrayboxSemanticPart.FOUNDATION) : null;
        }
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        addStructure(cells, terrain, structure, StructureCondition.INTACT);
        return cells.get(position);
    }

    public static int intactStructureCellCount(TerrainSurfacePlan terrain, SettlementStructure structure) {
        Objects.requireNonNull(terrain, "terrain"); Objects.requireNonNull(structure, "structure");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        addStructure(cells, terrain, structure, StructureCondition.INTACT);
        return cells.size();
    }

    /**
     * One immutable full-height occupancy view of a settlement's stable structures.
     * Bootstrap placement and later births deliberately use this same authoritative geometry
     * rather than re-deriving a partial footprint for every candidate coordinate.
     */
    private static final ImmutableResultView<String, Set<BlockPosition>> STRUCTURE_OCCUPANCY =
            new ImmutableResultView<>(SimulationCapacity.MAX_SETTLEMENTS);
    static java.util.Set<BlockPosition> intactStructureOccupancy(TerrainSurfacePlan terrain, java.util.List<SettlementStructure> structures) {
        Objects.requireNonNull(terrain, "terrain"); Objects.requireNonNull(structures, "structures");
        return STRUCTURE_OCCUPANCY.get(List.of(terrain,structures), "intact", () -> {
            Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
            structures.forEach(structure -> addStructure(cells, terrain, structure, StructureCondition.INTACT));
            return io.farfrontier.palemirror.frontier.v3.model.geometry.RegionalBlockSet.copyOf(cells.keySet());
        });
    }

    /** Public access floors support feet; they are not obstacles at their own support cell. */
    static java.util.Set<BlockPosition> intactStructurePedestrianObstacles(TerrainSurfacePlan terrain,
                                                                          java.util.List<SettlementStructure> structures) {
        Objects.requireNonNull(terrain, "terrain"); Objects.requireNonNull(structures, "structures");
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        structures.stream().filter(structure -> structure.definition().representation()
                        != io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED)
                .forEach(structure -> addStructure(cells, terrain, structure, StructureCondition.INTACT));
        return cells.entrySet().stream()
                .filter(entry -> !(entry.getValue().material() instanceof StructureMaterial.Authored))
                .filter(entry -> entry.getValue().semanticPart() != GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE)
                .map(Map.Entry::getKey).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    /** Full-intact organ occupancy used by the canonical hive actor slot compiler. */
    static synchronized java.util.Set<BlockPosition> intactOrganOccupancy(java.util.List<HiveOrgan> organs) {
        organs = List.copyOf(Objects.requireNonNull(organs, "organs"));
        var previous = ORGAN_OCCUPANCY.get(organs);
        if (previous != null) return previous;
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        organs.forEach(organ -> addOrgan(cells, organ));
        var result = java.util.Set.copyOf(cells.keySet());
        if (ORGAN_OCCUPANCY.size() >= 8) ORGAN_OCCUPANCY.remove(ORGAN_OCCUPANCY.keySet().iterator().next());
        ORGAN_OCCUPANCY.put(organs, result);
        return result;
    }

    /**
     * Resolves one full-intact semantic cell without consulting desired state.  Observations use
     * this baseline because a previous loss may already have removed the cell from the current
     * projection.  It deliberately covers every currently materializable owner kind.
     */
    public static GrayboxCell intactSemanticCell(FrontierBootstrap bootstrap, HiveColony colony, SubjectId owner, BlockPosition position) {
        return intactSemanticCell(bootstrap, colony, RouteTopology.initial(), owner, position);
    }

    /** Resolves intact geometry against the accepted canonical route topology. */
    public static GrayboxCell intactSemanticCell(FrontierBootstrap bootstrap, HiveColony colony, RouteTopology topology, SubjectId owner, BlockPosition position) {
        return intactSemanticCell(bootstrap, colony, topology, Map.of(), owner, position);
    }

    /** Resolves an intact semantic baseline including a retained construction worksite. */
    public static GrayboxCell intactSemanticCell(FrontierBootstrap bootstrap, HiveColony colony, RouteTopology topology,
                                                 Map<SubjectId, RouteConstruction> constructions, SubjectId owner, BlockPosition position) {
        Objects.requireNonNull(bootstrap, "bootstrap"); Objects.requireNonNull(colony, "hive colony");
        Objects.requireNonNull(topology, "route topology"); Objects.requireNonNull(constructions, "route constructions");
        Objects.requireNonNull(owner, "owner"); Objects.requireNonNull(position, "position");
        BioformLifecycle lifecycle = colony.bioformLifecycles().get(owner);
        if (lifecycle != null && lifecycle.homeSlot().isPresent()) {
            HiveCocoonSlot slot = lifecycle.homeSlot().orElseThrow();
            HiveOrgan hibernaculum = findHiveOrgan(bootstrap, colony, slot.hibernaculumId());
            if (position.equals(HiveCocoonPlan.cocoonCell(hibernaculum, slot))) {
                // The tray and its occupant are distinct exact semantic cells. Observation and
                // projection must agree on the occupant palette too.
                return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.HIVE_COCOON, owner), GrayboxMaterial.HIVE_COCOON, GrayboxSemanticPart.COCOON);
            }
        }
        for (Settlement settlement : bootstrap.settlements()) for (SettlementStructure structure : settlement.structures()) {
            if (structure.id().equals(owner)) return intactStructureCell(bootstrap.terrain(), structure, position);
        }
        for (HiveOrgan organ : bootstrap.hive().organs()) if (organ.id().equals(owner)) return intactOrganCell(bootstrap.terrain(), organ, position);
        HiveOrgan added = colony.addedOrgans().get(owner);
        if (added != null) return intactOrganCell(bootstrap.terrain(), added, position);
        for (Settlement settlement : bootstrap.settlements()) {
            if (!settlement.id().equals(owner)) continue;
            SettlementResidentIngressPlan.Plan ingress = SettlementResidentIngressPlan.compile(bootstrap.bounds(), bootstrap.terrain(), settlement,
                    SettlementBeds.declaredCapacity(settlement));
            if (ingress.foundationCells().contains(position)) {
                return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, owner), GrayboxMaterial.ROUTE_FOUNDATION, GrayboxSemanticPart.FOUNDATION);
            }
            if (ingress.ownedSurfaces().stream().map(SurfaceAnchor::support).anyMatch(position::equals)) {
                return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, owner), GrayboxMaterial.ROUTE, GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE);
            }
            if (SettlementLocalCirculation.foundationCells(bootstrap.terrain(), settlement).contains(position)) {
                return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, owner), GrayboxMaterial.ROUTE_FOUNDATION, GrayboxSemanticPart.FOUNDATION);
            }
            if (SettlementLocalCirculation.surfaceCells(settlement).contains(position)) {
                return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, owner), GrayboxMaterial.ROUTE, GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE);
            }
            if (InitialPavingPreparation.clearance(bootstrap.terrain(),settlement).contains(position)) {
                // Fabric replaces source vegetation before infrastructure AIR is composed.
                // A semantic query must preserve the same exact owner as that composition.
                for(var home:bootstrap.settlements())for(var building:home.structures())
                    if(intactStructureCell(bootstrap.terrain(),building,position)!=null)return null;
                return new GrayboxCell(position,target(PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE,owner),
                        InitialPavingPreparation.AIR,GrayboxSemanticPart.FOUNDATION);
            }
        }
        if (FrontierRouteNetwork.OWNER.equals(owner)) {
            if (FrontierRouteNetwork.isSurfaceCell(bootstrap, topology, position)) {
                return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, owner), GrayboxMaterial.ROUTE, GrayboxSemanticPart.ROUTE_SURFACE);
            }
            if (FrontierRouteNetwork.isFoundationCell(bootstrap, topology, position)) {
                return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, owner), GrayboxMaterial.ROUTE_FOUNDATION, GrayboxSemanticPart.ROUTE_FOUNDATION);
            }
        }
        RouteConstruction project = constructions.get(owner);
        if (project != null && EngineeringWorksite.intactStagingCells(bootstrap, topology, project).contains(position)) {
            return new GrayboxCell(position, target(PhysicalDeltaSemanticTargetKind.ROUTE_CONSTRUCTION, owner), GrayboxMaterial.WORKSITE, GrayboxSemanticPart.WORKSITE_STAGING);
        }
        return null;
    }

    public static int intactOrganCellCount(HiveOrgan organ) {
        Objects.requireNonNull(organ, "organ");
        if (organ.kind() == HiveOrganKind.HIBERNACULUM) {
            // An open 5×5 tray.  Cocoon blocks belong to individual bioforms and therefore are
            // projected separately by lifecycle state, not counted as organ tissue.
            return 25;
        }
        // addOrgan creates a 5x5 top (25 cells) plus the three lower perimeter rings
        // (3 * 16). A GANGLION reserves four two-cell exterior throats, while a STORE adds
        // its otherwise hollow central socket at y=0. Keep this
        // exact geometry formula beside the compiler instead of allocating a temporary
        // position/cell map on every infection or storage capability check.
        return 25 + 3 * 16 - (organ.kind() == HiveOrganKind.GANGLION ? 8 : 0) + (organ.containerId().isPresent() ? 1 : 0);
    }

    /** Exact organ-owned tissue plus terrain-provider hiveroot for damage accounting. */
    public static int intactOrganCellCount(TerrainSurfacePlan terrain, HiveOrgan organ) {
        return Math.addExact(intactOrganCellCount(organ), HiveOrganSupportPlan.foundationCells(terrain, organ).size());
    }

    private static GrayboxCell intactOrganCell(TerrainSurfacePlan terrain, HiveOrgan organ, BlockPosition position) {
        Map<BlockPosition, GrayboxCell> cells = new LinkedHashMap<>();
        addOrgan(cells, terrain, organ);
        return cells.get(position);
    }

    private static void addStructure(Map<BlockPosition, GrayboxCell> cells, TerrainSurfacePlan terrain, SettlementStructure structure, StructureCondition condition) {
        if (structure.definition().representation() == io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED) {
            var owned = new LinkedHashMap<>(io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSitePlan.compile(terrain, structure).preparation());
            for (var footing : SettlementStructureFootprint.foundationFill(terrain, structure))
                owned.put(footing, new GrayboxCell(footing, target(PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE, structure.id()),
                        SettlementStructureFootprint.foundationMaterial(), GrayboxSemanticPart.FOUNDATION));
            io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(structure).blocks().forEach((position, cell) -> {
                var prior = owned.get(position);
                if (prior != null && !prior.equals(cell) && (!prior.semanticTarget().equals(cell.semanticTarget()) || prior.semanticPart() != GrayboxSemanticPart.FOUNDATION))
                    throw new IllegalArgumentException("authored structure overlaps another owner at " + position);
                owned.put(position, cell);
            });
            // Compose this owner's earthwork/footings/fabric before testing inter-owner overlap.
            // Bulk preparation must never overwrite a previously admitted neighbouring structure.
            for (var cell : owned.values()) add(cells, cell.position(), PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE,
                    structure.id(), cell.material(), cell.semanticPart());
            return;
        }
        visitStructureCells(terrain, structure, condition, (position, part) -> {
            add(cells, position, PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE, structure.id(), structureMaterial(structure.kind(), part), part);
            return false;
        });
    }

    /**
     * Graybox stations stay simple colour-coded floor cubes. They are not an item container or
     * a second production authority: the retained service port and ProductionJob own both facts.
     */
    private static GrayboxMaterial structureMaterial(StructureKind kind, GrayboxSemanticPart part) {
        if (part == GrayboxSemanticPart.WORKSHOP_INPUT_STATION) return GrayboxMaterial.WORKSHOP_INPUT;
        if (part == GrayboxSemanticPart.WORKSHOP_PROCESS_STATION) return GrayboxMaterial.WORKSHOP_PROCESS;
        return switch (kind) {
            case HALL -> GrayboxMaterial.HALL; case HOUSING -> GrayboxMaterial.HOUSING; case FARM -> GrayboxMaterial.FARM;
            case WORKSHOP, SMELTERY, FORGE, WOODSHOP, TEXTILE_WORKSHOP, KITCHEN -> GrayboxMaterial.WORKSHOP; case DEPOT -> GrayboxMaterial.DEPOT; case INFIRMARY -> GrayboxMaterial.INFIRMARY;
        };
    }

    /** Iterates precisely the semantic cells used by materialization, stopping on visitor demand. */
    private static boolean visitStructureCells(TerrainSurfacePlan terrain, SettlementStructure structure, StructureCondition condition, StructureCellVisitor visitor) {
        if (condition == StructureCondition.DESTROYED && structure.definition().representation()
                != io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED) return false;
        if (structure.definition().representation() == io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.Representation.AUTHORED) {
            for (var cell : io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSitePlan.compile(terrain, structure).preparation().values())
                if (visitor.visit(cell.position(), cell.semanticPart())) return true;
            for (var footing : SettlementStructureFootprint.foundationFill(terrain, structure))
                if (visitor.visit(footing, GrayboxSemanticPart.FOUNDATION)) return true;
            for (var cell : io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(structure).blocks().values())
                if (visitor.visit(cell.position(), cell.semanticPart())) return true;
            return false;
        }
        SettlementAccessPort access = structure.kind() == StructureKind.HALL ? SettlementAccessPort.forHall(structure) : null;
        SettlementDepotServicePort depotService = structure.kind() == StructureKind.DEPOT ? SettlementDepotServicePort.forDepot(structure) : null;
        SettlementWorkshopServicePort workshopService = ProductionFacilityLayout.supports(structure.kind()) ? SettlementWorkshopServicePort.forWorkshop(structure) : null;
        SettlementInfirmaryTreatmentPort treatment = structure.kind() == StructureKind.INFIRMARY ? SettlementInfirmaryTreatmentPort.forInfirmary(structure) : null;
        GrayboxSemanticPart foundation = GrayboxSemanticPart.FOUNDATION;
        for (BlockPosition footing : SettlementStructureFootprint.foundationFill(terrain, structure)) {
            if (visitor.visit(footing, workshopFloorPart(workshopService, footing, foundation))) return true;
        }
        int width = SettlementStructureFootprint.width(structure.kind());
        int depth = SettlementStructureFootprint.depth(structure.kind());
        int height = condition == StructureCondition.DAMAGED ? 2 : switch (structure.kind()) {
            case HALL -> 5; case DEPOT, WORKSHOP, SMELTERY, FORGE, WOODSHOP, TEXTILE_WORKSHOP -> 4; default -> 3;
        };
        for (int x = -width / 2; x <= (width - 1) / 2; x++) for (int z = -depth / 2; z <= (depth - 1) / 2; z++) {
            BlockPosition floor = structure.anchor().offset(x, 0, z);
            if (visitor.visit(floor, workshopFloorPart(workshopService, floor, foundation))) return true;
            for (int y = 1; y < height; y++) if (x == -width / 2 || x == (width - 1) / 2 || z == -depth / 2 || z == (depth - 1) / 2) {
                BlockPosition wall = structure.anchor().offset(x, y, z);
                if ((access == null || !access.throatAirCells().contains(wall))
                        && (depotService == null || !depotService.throatAirCells().contains(wall))
                        && (workshopService == null || !workshopService.throatAirCells().contains(wall))
                        && (treatment == null || !treatment.throatAirCells().contains(wall))
                        && visitor.visit(wall, GrayboxSemanticPart.WALL)) return true;
            }
            BlockPosition roof = structure.anchor().offset(x, height, z);
            if ((access == null || !access.throatAirCells().contains(roof))
                    && (depotService == null || !depotService.throatAirCells().contains(roof))
                    && (workshopService == null || !workshopService.throatAirCells().contains(roof))
                    && (treatment == null || !treatment.throatAirCells().contains(roof))
                    && visitor.visit(roof, GrayboxSemanticPart.ROOF)) return true;
        }
        if (access != null) for (SurfaceAnchor surface : access.ownedSurfaces()) {
            if (visitor.visit(surface.support(), GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE)) return true;
        }
        if (depotService != null) for (SurfaceAnchor surface : depotService.ownedAccessSurfaces()) {
            if (visitor.visit(surface.support(), GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE)) return true;
        }
        if (workshopService != null) for (SurfaceAnchor surface : workshopService.ownedAccessSurfaces()) {
            if (visitor.visit(surface.support(), GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE)) return true;
        }
        if (treatment != null) for (SurfaceAnchor surface : treatment.ownedAccessSurfaces()) {
            if (visitor.visit(surface.support(), GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE)) return true;
        }
        return false;
    }

    private static GrayboxSemanticPart workshopFloorPart(SettlementWorkshopServicePort workshop, BlockPosition floor,
                                                         GrayboxSemanticPart fallback) {
        if (workshop == null) return fallback;
        if (workshop.inputStation().support().equals(floor)) return GrayboxSemanticPart.WORKSHOP_INPUT_STATION;
        if (workshop.workStation().support().equals(floor)) return GrayboxSemanticPart.WORKSHOP_PROCESS_STATION;
        return fallback;
    }

    private static void addOrgan(Map<BlockPosition, GrayboxCell> cells, TerrainSurfacePlan terrain, HiveOrgan organ) {
        GrayboxMaterial material = organMaterial(organ);
        for (BlockPosition root : HiveOrganSupportPlan.foundationCells(terrain, organ)) {
            // Hiveroot is organ-owned support, not a second organ body.  Its FOUNDATION
            // semantic makes the generic executor require a real lower block while its
            // exact organ owner keeps physical loss/accounting causal.
            add(cells, root, PhysicalDeltaSemanticTargetKind.HIVE_ORGAN, organ.id(), material, GrayboxSemanticPart.FOUNDATION);
        }
        addOrgan(cells, organ, material);
    }

    private static void addOrgan(Map<BlockPosition, GrayboxCell> cells, HiveOrgan organ) {
        addOrgan(cells, organ, organMaterial(organ));
    }

    private static GrayboxMaterial organMaterial(HiveOrgan organ) {
        GrayboxMaterial material = switch (organ.kind()) {
            case GANGLION -> GrayboxMaterial.HIVE_GANGLION; case RELAY -> GrayboxMaterial.HIVE_RELAY;
            case BROOD -> GrayboxMaterial.HIVE_BROOD; case STORE -> GrayboxMaterial.HIVE_STORE;
            case DIGESTER -> GrayboxMaterial.HIVE_DIGESTER; case HIBERNACULUM -> GrayboxMaterial.HIVE_HIBERNACULUM;
            case MORPHER -> GrayboxMaterial.HIVE_MORPHER; case SPORULATOR -> GrayboxMaterial.HIVE_SPORULATOR;
            case SENSOR -> GrayboxMaterial.HIVE_SENSOR;
        };
        return material;
    }

    private static void addOrgan(Map<BlockPosition, GrayboxCell> cells, HiveOrgan organ, GrayboxMaterial material) {
        if (organ.kind() == HiveOrganKind.HIBERNACULUM) {
            // Unlike sealed hive organs, a hibernaculum is deliberately a shallow open tray.
            // Its living cocoons are visible, reachable and individually causal to the player.
            for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) {
                add(cells, organ.anchor().offset(x, 0, z), PhysicalDeltaSemanticTargetKind.HIVE_ORGAN, organ.id(), material, GrayboxSemanticPart.HIVE_TISSUE);
            }
            return;
        }
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) for (int y = 0; y <= 3; y++) {
            // The four exact two-cell Ganglion throats are semantic ports, not a later mob
            // exception: task assembly retains one exterior port, while the physical grammar
            // visibly exposes all valid directions without a hidden anchor offset.
            boolean ganglionThroat = organ.kind() == HiveOrganKind.GANGLION && y > 0 && y < 3
                    && (Math.abs(x) == 2 && z == 0 || Math.abs(z) == 2 && x == 0);
            if (!ganglionThroat && (y == 3 || Math.abs(x) == 2 || Math.abs(z) == 2)) {
                add(cells, organ.anchor().offset(x, y, z), PhysicalDeltaSemanticTargetKind.HIVE_ORGAN, organ.id(), material, GrayboxSemanticPart.HIVE_TISSUE);
            }
        }
        // A STORE is hollow like the other organs, but its exact chest must stand on a planned
        // tissue socket rather than on an arbitrary world block.
        if (organ.containerId().isPresent()) add(cells, organ.anchor(), PhysicalDeltaSemanticTargetKind.HIVE_ORGAN, organ.id(), material, GrayboxSemanticPart.HIVE_TISSUE);
    }

    private static void addOccupiedCocoons(Map<BlockPosition, GrayboxCell> cells, FrontierBootstrap bootstrap, HiveColony colony) {
        // WAKING is task custody, not a physical removal.  Until the registered RELEASE
        // executor records its exact receipt, this remains the player's real breakable cocoon.
        // Removing it from desired geometry here would make a task selection silently erase
        // physical cause before either the executor or an ordinary player had acted.
        colony.bioformLifecycles().entrySet().stream().filter(entry -> entry.getValue().phase().occupiesCocoon()
                        || entry.getValue().phase() == BioformLifecyclePhase.WAKING)
                .sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                    HiveCocoonSlot slot = entry.getValue().homeSlot().orElseThrow();
                    BlockPosition position = HiveCocoonPlan.cocoonCell(findHiveOrgan(bootstrap, colony, slot.hibernaculumId()), slot);
                    add(cells, position, PhysicalDeltaSemanticTargetKind.HIVE_COCOON, entry.getKey(), GrayboxMaterial.HIVE_COCOON, GrayboxSemanticPart.COCOON);
                });
    }

    private static HiveOrgan findHiveOrgan(FrontierBootstrap bootstrap, HiveColony colony, SubjectId id) {
        return java.util.stream.Stream.concat(bootstrap.hive().organs().stream(), colony.addedOrgans().values().stream())
                .filter(organ -> organ.id().equals(id)).findFirst().orElseThrow(() -> new IllegalArgumentException("unknown hive organ: " + id.value()));
    }

    private static void addRoutes(Map<BlockPosition, GrayboxCell> cells, FrontierBootstrap bootstrap, RouteTopology topology) {
        FrontierRouteNetwork.RouteFootprint footprint = FrontierRouteNetwork.footprint(bootstrap, topology);
        footprint.foundationCells().forEach(position -> {
            if (!cells.containsKey(position)) add(cells, position, PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER, GrayboxMaterial.ROUTE_FOUNDATION, GrayboxSemanticPart.ROUTE_FOUNDATION);
        });
        for (Settlement settlement : bootstrap.settlements()) {
            SettlementResidentIngressPlan.Plan ingress = SettlementResidentIngressPlan.compile(bootstrap.bounds(), bootstrap.terrain(), settlement,
                    SettlementBeds.declaredCapacity(settlement));
            for (BlockPosition foundation : ingress.foundationCells()) {
                if (cells.containsKey(foundation)) continue;
                add(cells, foundation, PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, settlement.id(), GrayboxMaterial.ROUTE_FOUNDATION, GrayboxSemanticPart.FOUNDATION);
            }
            for (BlockPosition foundation : SettlementLocalCirculation.foundationCells(bootstrap.terrain(), settlement)) {
                if (cells.containsKey(foundation)) continue;
                add(cells, foundation, PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, settlement.id(), GrayboxMaterial.ROUTE_FOUNDATION, GrayboxSemanticPart.FOUNDATION);
            }
        }
        footprint.surfaceCells().forEach(position -> {
            GrayboxCell existing = cells.get(position);
            // A Hall's declared sill is the one intentional seam where the public carriageway
            // meets a facility.  It remains Hall-owned so damage has Hall provenance, while the
            // route topology can still require the physical support.  Any other overlap is an
            // invalid compiler layout, never an arbitrary ownership winner.
            if (existing != null && existing.semanticPart() == GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE) return;
            if (existing != null && existing.material().emptySpace()) cells.remove(position);
            add(cells, position, PhysicalDeltaSemanticTargetKind.ROUTE_NETWORK, FrontierRouteNetwork.OWNER, GrayboxMaterial.ROUTE, GrayboxSemanticPart.ROUTE_SURFACE);
        });
        for (Settlement settlement : bootstrap.settlements()) {
            SettlementResidentIngressPlan.Plan ingress = SettlementResidentIngressPlan.compile(bootstrap.bounds(), bootstrap.terrain(), settlement,
                    SettlementBeds.declaredCapacity(settlement));
            for (SurfaceAnchor surface : SettlementPedestrianGround.localSupports(bootstrap, settlement.id()).values()) {
                BlockPosition position = surface.support();
                // The Hall route node is deliberately already route-network owned. Every other
                // compiled sidewalk cell belongs to the settlement's public circulation plan;
                // an audit/materializer may observe loss but never replace it opportunistically.
                var existing = cells.get(position);
                if (existing != null && !existing.material().emptySpace()) continue;
                if (existing != null) cells.remove(position);
                add(cells, position, PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE, settlement.id(), GrayboxMaterial.ROUTE, GrayboxSemanticPart.PUBLIC_ACCESS_SURFACE);
            }
            for(var position:InitialPavingPreparation.clearance(bootstrap.terrain(),settlement)) {
                var existing=cells.get(position);
                // An entrance's explicit air retains its building owner, just like its sill.
                if(existing!=null) {
                    // Authored fabric already replaces this source cell; keep its exact owner.
                    continue;
                }
                add(cells,position,PhysicalDeltaSemanticTargetKind.SETTLEMENT_INFRASTRUCTURE,settlement.id(),
                        InitialPavingPreparation.AIR,GrayboxSemanticPart.FOUNDATION);
            }
        }
    }

    private static void addActiveWorksiteStaging(Map<BlockPosition, GrayboxCell> cells, FrontierWorldState state) {
        activeWorksiteStaging(state).forEach((projectId, positions) -> positions.forEach(position ->
                add(cells, position, PhysicalDeltaSemanticTargetKind.ROUTE_CONSTRUCTION, projectId, GrayboxMaterial.WORKSITE, GrayboxSemanticPart.WORKSITE_STAGING)));
    }

    private static Map<SubjectId, java.util.List<BlockPosition>> activeWorksiteStaging(FrontierWorldState state) {
        Map<SubjectId, java.util.List<BlockPosition>> staging = new LinkedHashMap<>();
        state.routeConstructions().values().stream().sorted(java.util.Comparator.comparing(RouteConstruction::id)).forEach(project -> {
            java.util.List<BlockPosition> positions = EngineeringWorksite.activeStagingCells(state.bootstrap(), state.routeTopology(), project);
            if (!positions.isEmpty()) staging.put(project.id(), positions);
        });
        return Map.copyOf(staging);
    }

    private static void add(Map<BlockPosition, GrayboxCell> cells, BlockPosition position, PhysicalDeltaSemanticTargetKind targetKind, SubjectId owner, StructureMaterial material,
                            GrayboxSemanticPart part) {
        GrayboxCell cell = new GrayboxCell(position, target(targetKind, owner), material, part);
        GrayboxCell prior = cells.putIfAbsent(position, cell);
        if (prior != null && !prior.equals(cell)) throw new IllegalArgumentException("overlapping graybox cells at " + position);
        if (cells.size() > MAX_CELLS) throw new IllegalArgumentException("graybox plan cell limit exceeded");
    }
    private static PhysicalDeltaSemanticTarget target(PhysicalDeltaSemanticTargetKind kind, SubjectId owner) {
        return new PhysicalDeltaSemanticTarget(kind, owner);
    }

    @FunctionalInterface
    private interface StructureCellVisitor {
        boolean visit(BlockPosition position, GrayboxSemanticPart part);
    }

}
