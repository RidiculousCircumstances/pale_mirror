package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.agriculture.CultivationRules;
import io.farfrontier.palemirror.frontier.v3.model.agriculture.OpenSky;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;

/** Agriculture's suitability predicate over shared geometry and reachable-area discovery. No mutation or forced chunks. */
public final class FieldDevelopmentLand {
    /** Probe counts, not distinct land area; cached advice retains the same
     * search evidence. A bounded empty search is never proof of barren land. */
    public record SearchObservation(int radius, int availableParcels, int sampled, int walkExamined,
            boolean walkLimitReached, boolean surveyLimitReached, Map<String, Long> checks,
            List<SurfaceAnchor> suitableExamples) {
        public SearchObservation { checks = Map.copyOf(checks); suitableExamples = List.copyOf(suitableExamples); }
        static SearchObservation absent() { return new SearchObservation(0, 0, 0, 0, false, false, Map.of(), List.of()); }
    }
    /** Current land owners supply their own declarations and shared rights.
     * Geometry is read only; its historical economic projection is not consulted. */
    public record Input(FrontierWorldState geometry, ResourceSiteState resourceSites,
            io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState siteUses,
            RegionalColumnSet protectedColumns, Map<Region, SurveyedTerrain> surveys) {
        public Input(FrontierWorldState geometry, ResourceSiteState resourceSites, SiteUseState siteUses, RegionalColumnSet protectedColumns) {
            this(geometry, resourceSites, siteUses, protectedColumns, Map.of());
        }
        public Input { surveys = Map.copyOf(surveys); Objects.requireNonNull(geometry); Objects.requireNonNull(resourceSites); Objects.requireNonNull(siteUses); Objects.requireNonNull(protectedColumns); }
        public static Input owned(FrontierWorldState geometry, ResourceSiteState fields,
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState rights,
                Map<SubjectId, ResourceFieldLayout> allManagedFields) {
            return owned(geometry, fields, rights, allManagedFields, Map.of());
        }
        public static Input owned(FrontierWorldState geometry, ResourceSiteState fields, SiteUseState rights,
                Map<SubjectId, ResourceFieldLayout> allManagedFields, Map<Region, SurveyedTerrain> surveys) {
            if (fields.cycles().entrySet().stream().anyMatch(entry -> !entry.getValue().layout().equals(allManagedFields.get(entry.getKey()))))
                throw new IllegalArgumentException("land survey omitted its own managed field footprint");
            return new Input(geometry, fields, rights, LandUseExclusions.columns(geometry, allManagedFields), surveys);
        }
        static Input snapshot(FrontierWorldState state) { return new Input(state, state.resourceSites(), state.siteUses(), LandUseExclusions.columns(state)); }
        FrontierBootstrap bootstrap() { return geometry.bootstrap(); }
        boolean clearsCover() { return bootstrap().ruleset().labour().commonWork().isPresent(); }
        /** Whether these rules let a crop stand here; earlier rules never looked above it. On field land the crown of a
         * felled tree withers and no other tree is set there, so leaves without a trunk near them shade nothing. */
        boolean lit(KnownBlockGeometry<NavigationBlockState> knowledge, BlockPosition crop) {
            if (bootstrap().ruleset().fields().cultivation().filter(CultivationRules::openSky).isEmpty()) return true;
            boolean cleared = io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround.of(bootstrap()).field(crop.x(), crop.z());
            return OpenSky.above(crop, at -> knowledge.at(at).map(KnownBlockGeometry.Sample::block)
                    .filter(block -> !cleared || !ApproachClearing.naturalLeaves(block) || OpenSky.trunkNear(at, near -> knowledge.at(near).map(sample -> sample.block().kind())))
                    .map(NavigationBlockState::kind));
        }
        ResourceSite resourceSite(SubjectId id) { return resourceSites.descriptor(bootstrap(), id); }
        int yield(ResourceSiteKind crop, BlockPosition position) { return FieldAgronomy.yield(bootstrap(), crop, position, surveys); }
        DevelopmentGroundKnowledge ground() { return new DevelopmentGroundKnowledge(geometry, protectedColumns, surveys); }
        boolean matches(Input current) { return geometry == current.geometry && resourceSites == current.resourceSites
                && siteUses == current.siteUses && protectedColumns == current.protectedColumns && surveys.equals(current.surveys); }
    }
    private record Origin(SubjectId facilityId,List<SurfaceAnchor> starts) {
        private Origin { Objects.requireNonNull(facilityId);starts=List.copyOf(starts);if(starts.isEmpty())throw new IllegalArgumentException("field origin lacks a declared approach"); }
    }
    private record Query(SubjectId home, ResourceSiteKind crop, int limit, int need) { }
    private record SearchArea(SurfaceAnchor origin, int radius, List<SiteUseState.Area> parcels, boolean extended) {
        boolean permits(BlockPosition point) { return parcels.stream().anyMatch(parcel -> parcel.extent().contains(point)); }
        long distance(SurfaceAnchor surface) {
            return parcels.stream().mapToLong(parcel -> distance(parcel, surface)).min().orElse(Long.MAX_VALUE);
        }
        private static long distance(SiteUseState.Area parcel, SurfaceAnchor surface) {
            var min = parcel.extent().min(); var max = parcel.extent().max();
            return Math.max(0L, Math.max((long) min.x() - surface.x(), (long) surface.x() - max.x()))
                    + Math.max(0L, Math.max((long) min.z() - surface.z(), (long) surface.z() - max.z()));
        }
        static SearchArea select(Input state, SubjectId home, Origin origin) {
            var centre = origin.starts().getFirst();
            int radius = state.bootstrap().ruleset().fields().cultivation().orElseThrow().searchRadius();
            var available = availableAreas(state, home);
            boolean natural = state.bootstrap().terrain().surveyedTerrain().isPresent();
            if (natural) {
                var limits = state.bootstrap().ruleset().genesis().natural().orElseThrow();
                // Land rights and observed soil apply equally to initial and
                // later surveys. An observation inside an existing parcel
                // does not need to create a new parcel to be considered.
                int surveyedRange = limits.settlementSurveyRadius() + 2 * limits.landParcelChunks() * 16 + 32;
                radius = Math.min(512, surveyedRange);
            }
            int range = radius;
            var local = available.stream().filter(parcel -> intersects(parcel, centre, range)).toList();
            return new SearchArea(centre, range, local, natural);
        }
        private static boolean intersects(SiteUseState.Area parcel, SurfaceAnchor centre, int radius) {
            var min = parcel.extent().min(); var max = parcel.extent().max();
            return min.x() <= centre.x() + radius && max.x() >= centre.x() - radius
                    && min.z() <= centre.z() + radius && max.z() >= centre.z() - radius;
        }
    }
    private record Facts(FrontierBootstrap bootstrap, List<ResourceSite> fields, Origin origin, SearchArea search,
            Object geometryVersion,
            Optional<PedestrianGeometryRevision> regional,
            Set<Region> regions,
            KnownBlockReadWitness<NavigationBlockState> blocks, List<FieldDevelopmentCell> cells, SearchObservation observation, boolean redirected) { }
    private static final int MAX_ENTRIES = SimulationCapacity.MAX_SETTLEMENTS * 2, MAX_QUERY_READS = 16_384, MAX_RETAINED_READS = 131_072;
    /** Which crop places of a chunk stand in the open, kept while nothing near them changes. A survey asks about every
     * suitable cell of every parcel again after any change of the ground, however far away. */
    private static final BoundedValueMemo<Object, Map<BlockPosition, Boolean>> LIGHT = BoundedValueMemo.readMostly(2_048);
    private static final Map<Query, Facts> LAND = new LinkedHashMap<>(16, .75f, true);
    private static int retainedReads;
    /** Opaque reachability/suitability result tied to one exact immutable world input. */
    public static final class Survey {
        private final Input state; private final SubjectId home;private final ResourceSiteKind crop;
        private final List<ResourceSite> fields; private final List<FieldDevelopmentCell> cells;private final Optional<Origin> origin;
        private final Optional<Facts> evidence;
        private final List<io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area> availableAreas;
        private final int limit;
        private final Optional<WorldBounds> geometryFootprint;
        private Survey(Input state, SubjectId home,ResourceSiteKind crop, List<ResourceSite> fields, List<FieldDevelopmentCell> cells, Optional<Origin> origin) {
            this(state,home,crop,fields,cells,origin,Optional.empty(),-1);
        }
        private Survey(Input state, SubjectId home,ResourceSiteKind crop, List<ResourceSite> fields,
                List<FieldDevelopmentCell> cells, Optional<Origin> origin, Optional<Facts> evidence, int limit) {
            this.state = state; this.home = home;this.crop=crop; this.fields = List.copyOf(fields); this.cells = List.copyOf(cells);this.origin=origin;
            this.evidence=evidence;this.limit=limit;this.availableAreas=limit==0?List.of():availableAreas(state,home);
            geometryFootprint = evidence.map(Facts::regions).filter(regions -> !regions.isEmpty()).map(regions -> {
                int minX = regions.stream().mapToInt(Region::x).min().orElseThrow() * 16 - 16;
                int minZ = regions.stream().mapToInt(Region::z).min().orElseThrow() * 16 - 16;
                int maxX = (regions.stream().mapToInt(Region::x).max().orElseThrow() + 1) * 16 + 16;
                int maxZ = (regions.stream().mapToInt(Region::z).max().orElseThrow() + 1) * 16 + 16;
                return new WorldBounds(minX, minZ, maxX - minX, maxZ - minZ);
            });
        }
        /** Fence a completed worker validation by its complete survey footprint,
         * including a conservative extra collision halo. Remote native observations
         * cannot cancel this evidence; structural inputs and every local page still must match. */
        public boolean geometryInputsUnchanged(FrontierWorldState before, FrontierWorldState after) {
            return KnownPedestrianRouteKnowledge.sameGeometryInputs(before, after)
                    || geometryFootprint.filter(area -> KnownPedestrianRouteKnowledge.sameGeometryInputs(before, after, area)).isPresent();
        }
        public ResourceSiteKind crop() { return crop; }
        public List<FieldDevelopmentCell> cells() { return cells; }
        public int originStartCount() { return origin.map(value -> value.starts().size()).orElse(0); }
        public SearchObservation searchObservation() { return evidence.map(Facts::observation).orElseGet(SearchObservation::absent); }
        String emptyReason() {
            if (limit == 0) return "NO_LAND_EXPANSION_DEMAND";
            if (origin.isEmpty()) return "NO_REACHABLE_FARM_APPROACH";
            if (limit < 0) return "NO_REGISTERED_PARCEL_IN_RANGE";
            if (cells.isEmpty() && evidence.isPresent()) {
                var search = searchObservation();
                if (search.walkLimitReached() || search.surveyLimitReached()) return "SEARCH_LIMIT_REACHED";
                if (search.checks().getOrDefault("SUITABLE", 0L) == 0) return "NO_SUITABLE_CONFIRMED_CELLS";
                if (search.walkExamined() == 0) return "UNCONFIRMED_APPROACHES";
            }
            return cells.isEmpty() ? "NO_REACHABLE_CELLS_FOUND" : "NO_NEW_CELLS_SELECTED";
        }
        public SubjectId facilityId() { return origin.orElseThrow(()->new IllegalArgumentException("land survey lacks a facility origin")).facilityId(); }
        public Survey select(List<FieldDevelopmentCell> selected) {
            if (!new HashSet<>(cells).containsAll(selected) || new HashSet<>(selected).size() != selected.size())
                throw new IllegalArgumentException("land selection contains unsurveyed or duplicate cells");
            return new Survey(state, home,crop, fields, selected,origin,evidence,limit);
        }
        /** A completed private selection may refresh evidence, never retain its
         * old exact admission. Incomplete/no-origin surveys keep the existing
         * exact owner path rather than pretending to prove a negative. */
        boolean supportsConditionalAdmission() { return limit == 0 || evidence.isPresent(); }
        public Optional<Survey> refresh(Input current, SubjectId owner, List<ResourceSite> sourceFields) {
            return refresh(current, owner, sourceFields, false);
        }
        /** Positive admission retains its selected cells and reachability proof.
         * Changed availability elsewhere is not a dependency of that decision. */
        public Optional<Survey> refreshSelected(Input current, SubjectId owner, List<ResourceSite> sourceFields) {
            return refresh(current, owner, sourceFields, true);
        }
        private Optional<Survey> refresh(Input current, SubjectId owner, List<ResourceSite> sourceFields, boolean selectedOnly) {
            if (state.bootstrap()!=current.bootstrap() || !home.equals(owner) || !fields.equals(sourceFields)
                    || !selectedOnly && limit!=0 && !availableAreas.equals(availableAreas(current,home))) return Optional.empty();
            if (limit == 0) return Optional.of(new Survey(current,home,crop,sourceFields,List.of(),Optional.empty(),Optional.empty(),0));
            if (evidence.isEmpty()) return Optional.empty();
            var proof=evidence.orElseThrow();
            var geometry=KnownPedestrianRouteKnowledge.forSettlement(current.geometry(),home,List.of()).geometry();
            var currentOrigin=origin(current,home,sourceFields,geometry);
            if (!origin.equals(currentOrigin)) return Optional.empty();
            var regional=geometry.regionalRevision();
            boolean sameGeometry=regional.isPresent() && proof.regional().isPresent()
                    ? regional.orElseThrow().matches(proof.regional().orElseThrow(),proof.regions())
                    : Objects.equals(geometry.version(),proof.geometryVersion());
            var knowledge=current.ground();
            if (!sameGeometry || !proof.blocks().matches(knowledge)) return Optional.empty();
            var fresh=new ArrayList<FieldDevelopmentCell>(cells.size());
            for (var cell:cells) {
                var value=candidate(current,crop,knowledge,cell.support());
                if(value.isEmpty() || current.siteUses().candidate(home,
                        io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,cell.crop()).isEmpty())
                    return Optional.empty();
                fresh.add(value.orElseThrow());
            }
            return Optional.of(new Survey(current,home,crop,sourceFields,fresh,currentOrigin,evidence,limit));
        }
        Optional<Survey> refresh(FrontierWorldState current, SubjectId owner, List<ResourceSite> sourceFields) {
            return refresh(Input.snapshot(current), owner, sourceFields);
        }
        void require(FrontierWorldState current, SubjectId owner, List<ResourceSite> sourceFields) {
            require(Input.snapshot(current), owner, sourceFields);
        }
        public void require(Input current, SubjectId owner, List<ResourceSite> sourceFields) {
            if (!state.matches(current) || !home.equals(owner) || !fields.equals(sourceFields))
                throw new IllegalArgumentException("land admission has stale or foreign survey evidence");
        }
    }
    public static Survey survey(Input state,SubjectId home,List<ResourceSite> fields,int limit) {
        return survey(state,home,state.bootstrap().ruleset().fields().cultivationCrop(),fields,limit);
    }
    public static Survey survey(Input state, SubjectId home,ResourceSiteKind cropKind, List<ResourceSite> fields, int limit) {
        var preparation=prepare(state,home,cropKind,fields,limit);
        for (;;) {
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException("land survey interrupted");
            var result=preparation.advance(512);if(result.isPresent())return result.orElseThrow();
        }
    }
    public static Preparation prepare(Input state,SubjectId home,ResourceSiteKind crop,List<ResourceSite> fields,int limit) {
        return new Preparation(state,home,crop,fields,limit,limit);
    }
    /** {@code need} is all the new land this crop still wants: the district must have room for it, not just for this turn. */
    public static Preparation prepare(Input state,SubjectId home,ResourceSiteKind crop,List<ResourceSite> fields,int limit,int need) {
        return new Preparation(state,home,crop,fields,limit,Math.max(limit,need));
    }
    /** One immutable captured survey, resumed only by its owning advice. Cache
     * publication happens after the full discovery, never for a partial frontier. */
    public static final class Preparation {
        private final Input state;
        private final SubjectId home;
        private final ResourceSiteKind cropKind;
        private final List<ResourceSite> fields;
        private final int limit, need;
        private boolean initialized;
        private Discovery discovery;
        private java.util.function.Function<List<FieldDevelopmentCell>,Survey> finish;
        private Survey completed;
        private Preparation(Input state,SubjectId home,ResourceSiteKind crop,List<ResourceSite> fields,int limit,int need) {
            this.state=state;this.home=home;cropKind=crop;this.fields=List.copyOf(fields);this.limit=limit;this.need=need;
        }
        public Optional<Survey> advance(int workBudget) {
            if(workBudget<1)throw new IllegalArgumentException("empty land survey slice");
            if(!initialized) { completed=initialize();initialized=true; }
            if(completed!=null)return Optional.of(completed);
            var cells=discovery.advance(workBudget);
            if(cells.isEmpty())return Optional.empty();
            completed=finish.apply(cells.orElseThrow());discovery=null;finish=null;
            return Optional.of(completed);
        }
        private Survey initialize() {
            if (fields.stream().map(ResourceSite::id).distinct().count() != fields.size()
                    || fields.stream().anyMatch(field -> field.kind()!=cropKind || !field.settlementId().equals(home)
                        || !field.equals(state.resourceSite(field.id()))))
                throw new IllegalArgumentException("field survey has stale or foreign declared sources");
            if (limit <= 0) return new Survey(state, home,cropKind, fields, List.of(),Optional.empty(),Optional.empty(),0);
            var knowledge = state.ground();
            var geometry = KnownPedestrianRouteKnowledge.forSettlement(state.geometry(), home, List.of()).geometry();
            var origin=origin(state,home,fields,geometry);
            if(origin.isEmpty())return new Survey(state,home,cropKind,fields,List.of(),Optional.empty());
            var selectedOrigin=origin.orElseThrow();
            var search = SearchArea.select(state, home, selectedOrigin);
            if (search.parcels().isEmpty()) return new Survey(state, home, cropKind, fields, List.of(), origin);
            var query = new Query(home,cropKind, limit, need);
            Facts retained;
            synchronized (LAND) { retained = LAND.get(query); }
            var currentRegional = geometry.regionalRevision();
            boolean sameGeometry = retained != null && (currentRegional.isPresent() && retained.regional().isPresent()
                    ? currentRegional.orElseThrow().matches(retained.regional().orElseThrow(), retained.regions())
                    : Objects.equals(geometry.version(), retained.geometryVersion()));
            boolean reusable = retained != null && retained.bootstrap() == state.bootstrap()
                    && retained.fields().equals(fields) && retained.origin().equals(selectedOrigin)
                    && retained.search().equals(search) && sameGeometry && retained.blocks().matches(knowledge);
            // An exhausted walk is not evidence of an empty parcel. Give
            // a spatially distinct target one fresh bounded review before
            // waiting for geometry/rights changes.
            boolean redirect = reusable && search.extended() && retained.cells().isEmpty() && !retained.redirected()
                        && retained.observation().walkLimitReached()
                        && retained.observation().checks().getOrDefault("WALK_TARGETS", 0L) > 1;
            if (reusable && !redirect) {
                // Only selection facts are reused. Refresh each admitted sample's
                // revision from this exact state; old observation metadata cannot
                // become permission for new development.
                var cells = retained.cells().stream().map(cell -> {
                    var fresh = candidate(state,cropKind,knowledge, cell.support()).orElseThrow();
                    return fresh.equals(cell) ? cell : fresh;
                }).toList();
                return selected(state,home,cropKind,fields,cells,origin,Optional.of(retained),limit);
            }
            // This is the complete possible ground/clearance query envelope,
            // including every seed and adjacent body columns. Regional source
            // tokens avoid dropping a large survey's proof at the point-read
            // ceiling; providers without them retain that unchanged ceiling.
            var footprint = regions(search, selectedOrigin);
            var regionalBlocks=KnownBlockReadWitness.regional(knowledge,footprint);
            var reads = new KnownBlockReadWitness.Recorder<NavigationBlockState>(knowledge, MAX_QUERY_READS);
            discovery = new Discovery(state,home,cropKind,selectedOrigin,search,limit,need,regionalBlocks.isPresent()?knowledge:reads,geometry,redirect);
            finish = cells -> {
                Optional<Facts> evidence=Optional.empty();
                var complete = regionalBlocks.or(reads::completed);
                if (complete.isPresent()) {
                    var facts = new Facts(state.bootstrap(), List.copyOf(fields), selectedOrigin, search, currentRegional.isPresent() ? null : geometry.version(),
                            currentRegional.map(revision -> revision.restrictedTo(footprint)), footprint, complete.orElseThrow(), cells, discovery.observation(), redirect);
                    evidence=Optional.of(facts);
                    synchronized (LAND) {
                        var old = LAND.put(query, facts);
                        retainedReads += facts.blocks().size() - (old == null ? 0 : old.blocks().size());
                        while (LAND.size() > MAX_ENTRIES || retainedReads > MAX_RETAINED_READS) {
                            var iterator = LAND.entrySet().iterator();
                            retainedReads -= iterator.next().getValue().blocks().size(); iterator.remove();
                        }
                    }
                }
                return selected(state,home,cropKind,fields,cells,origin,evidence,limit);
            };
            return null;
        }
    }
    private static Survey selected(Input state,SubjectId home,ResourceSiteKind cropKind,List<ResourceSite> fields,
            List<FieldDevelopmentCell> cells,Optional<Origin> origin,Optional<Facts> evidence,int limit) {
        // Cache residency never grants stale development authority.
        return new Survey(state,home,cropKind,fields,cells.stream().filter(cell->state.siteUses().candidate(home,
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,cell.crop()).isPresent()).toList(),origin,evidence,limit);
    }
    private static List<io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area> availableAreas(Input state,SubjectId home) {
        var kind=io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION;
        return state.siteUses().areas().values().stream().filter(area->area.kind()==kind
                && state.siteUses().available(area.id(),kind,home))
                .sorted(Comparator.comparing(io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area::id)).toList();
    }
    static List<FieldDevelopmentCell> read(Input state, SubjectId home, List<ResourceSite> fields, int limit) {
        return survey(state, home, fields, limit).cells();
    }
    static List<FieldDevelopmentCell> read(Input state,SubjectId home,ResourceSiteKind crop,List<ResourceSite> fields,int limit) {
        return survey(state,home,crop,fields,limit).cells();
    }
    /** Each survey and walking continuation uses the caller's slice budget.
     * The legacy unobserved grid also has a total sampling ceiling. */
    private static final class Discovery {
        private static final int[][] OFFSETS={{-1,0},{0,-1},{0,1},{1,0}};
        private static final int SAMPLE_LIMIT = 65_536;
        private final Input state;
        private final ResourceSiteKind crop;
        private final List<SurfaceAnchor> starts;
        private final SearchArea search;
        private final int limit,radius,searchBudget;
        private final KnownBlockGeometry<NavigationBlockState> knowledge;
        private final PedestrianRouteGeometry geometry;
        private final Map<SurfaceAnchor,FieldDevelopmentCell> accepted=new HashMap<>();
        private Iterator<SurfaceAnchor> surfaces=Collections.emptyIterator();
        private int startIndex,offset,x,z,samples;
        private boolean nearby,grid,gridColumn;
        private Iterator<SiteUseState.Area> pendingParcels;
        private boolean surveyingParcels, parcelColumnsRemain;
        private int parcelMaxX, parcelMinZ, parcelMaxZ;
        private final NavigableSet<SurfaceAnchor> observedCandidates;
        private ReachableSurfaceArea.Search flood;
        private List<FieldDevelopmentCell> completed;
        private final Map<String, Long> checks = new TreeMap<>();
        private final LinkedHashSet<SurfaceAnchor> suitableExamples = new LinkedHashSet<>();
        private int walkExamined;
        private boolean walkLimitReached, surveyLimitReached;
        private final boolean redirect;
        /** Present when the rules open land in whole plots. All suitable ground is then compared, not only the nearest. */
        private final Optional<io.farfrontier.palemirror.frontier.v3.model.land.LandPlots.Rules> plots;
        private final int share, need;
        private final List<SurfaceAnchor> worked;
        private final Set<SurfaceAnchor> suitable = new LinkedHashSet<>();
        private boolean plotted;
        /** Husbandry stays outside the towns. Their ground is opened only when nothing else can be reached. */
        private List<io.farfrontier.palemirror.frontier.v3.model.land.SettlementTerritory> towns;
        /** Farm parcels: a yard is walked and loaded in, whether or not anything is built on it. Never ploughed. */
        private final List<io.farfrontier.palemirror.frontier.v3.model.land.SettlementTerritory> yards;
        /** Plots kept for trees, which lie away from the farm. */
        private final io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround grove;
        private final Map<Region, Map<BlockPosition, Boolean>> light = new HashMap<>();
        /** Everything the answer reads lies in the crop's own column and within a crown of it. */
        private boolean lit(BlockPosition crop) {
            var here = new Region(crop.x() >> 4, crop.z() >> 4);
            var known = light.computeIfAbsent(here, region -> {
                var near = new HashSet<Region>();
                for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) near.add(new Region(region.x() + x, region.z() + z));
                return knowledge.regionalReadVersion(near).map(version -> LIGHT.get(List.of(region, version),
                        java.util.concurrent.ConcurrentHashMap::new)).orElseGet(HashMap::new);
            });
            var answer = known.get(crop);
            if (answer == null) known.put(crop, answer = state.lit(knowledge, crop));
            return answer;
        }
        private SearchObservation observation() {
            return new SearchObservation(radius, search.parcels().size(), samples, walkExamined, walkLimitReached,
                    surveyLimitReached, checks, List.copyOf(suitableExamples));
        }
        private Discovery(Input state,SubjectId home,ResourceSiteKind crop,Origin source,SearchArea search,int limit,int need,
                KnownBlockGeometry<NavigationBlockState> knowledge,PedestrianRouteGeometry geometry, boolean redirect) {
            this.redirect = redirect;
            this.state=state;this.crop=crop;starts=source.starts();this.search=search;this.limit=limit;
            this.knowledge=knowledge;this.geometry=geometry;this.need=need;
            var work = state.bootstrap().ruleset().labour().commonWork();
            plots = search.extended() && !redirect ? work.map(value -> value.plots()) : Optional.empty();
            share = work.map(value -> value.fieldShare()).orElse(1);
            towns = search.extended() ? work.stream().flatMap(value -> state.bootstrap().settlements().stream()
                    .map(town -> io.farfrontier.palemirror.frontier.v3.model.land.SettlementTerritory.of(town, value.townMargin()))).toList() : List.of();
            yards = towns.isEmpty() ? List.of() : state.bootstrap().settlements().stream().flatMap(town -> town.structures().stream())
                    .filter(building -> building.kind() == StructureKind.FARM).map(farm -> io.farfrontier.palemirror.frontier.v3.model.land.SettlementTerritory
                            .around(List.of(farm.placement().volume(farm.definition().parcel())), 1)).toList();
            grove = io.farfrontier.palemirror.frontier.v3.model.forestry.HusbandryGround.of(state.bootstrap());
            worked = plots.isEmpty() ? List.of() : state.resourceSites().siteIdsIn(home).stream().sorted()
                    .flatMap(id -> state.resourceSites().cycle(id).layout().cells().stream()).map(ResourceFieldLayout.Cell::workstation).toList();
            var rules=state.bootstrap().ruleset().fields().cultivation().orElseThrow();
            radius=search.radius();searchBudget=Math.min(65536,Math.multiplyExact(rules.maximumCells(),towns.isEmpty()?4:16));
            x=search.origin().x()-radius;z=search.origin().z()-radius;
            observedCandidates = new TreeSet<>(Comparator.comparingLong(search.origin()::manhattanDistance)
                    .thenComparingInt(SurfaceAnchor::x).thenComparingInt(SurfaceAnchor::z).thenComparingInt(SurfaceAnchor::y));
            // Natural parcels already carry observed surface/climate columns.
            // Find actual agricultural targets before paying for reachability
            // across dry or occupied ground around the farm.
            if (search.extended()) { nearby = true; beginParcelSurvey(); }
        }
        Optional<List<FieldDevelopmentCell>> advance(int workBudget) {
            if(completed!=null)return Optional.of(completed);
            while(workBudget>0) {
                if(flood!=null) {
                    var result=flood.advance(workBudget);
                    if(result.isEmpty())return Optional.empty();
                    var finished = result.orElseThrow();
                    walkExamined += finished.examined();
                    walkLimitReached |= finished.exhausted();
                    if (plotted && finished.selected().isEmpty()) {
                        // Nobody can walk to that district. Any nearer ground is better than none.
                        plotted = false; checks.put("UNREACHABLE_PLOTS", 1L);
                        flood = null; observedCandidates.clear();
                        suitable.stream().sorted(observedCandidates.comparator()).filter(this::workable).limit(limit).forEach(observedCandidates::add);
                        if (observedCandidates.isEmpty() && openTowns()) continue;
                        if (observedCandidates.isEmpty()) { completed = List.of(); return Optional.of(completed); }
                        beginFlood();
                        continue;
                    }
                    if (search.extended() && finished.exhausted() && finished.selected().isEmpty() && pendingParcels == null) {
                        beginParcelSurvey();
                        return Optional.empty();
                    }
                    if (finished.selected().isEmpty() && openTowns()) continue;
                    completed=finished.selected().stream().map(accepted::get).toList();
                    return Optional.of(completed);
                }
                workBudget--;
                if (surveyingParcels) {
                    if (!surfaces.hasNext() && !hasParcelColumn()) {
                        choosePlots();
                        if (observedCandidates.isEmpty() && openTowns()) continue;
                        if (observedCandidates.isEmpty()) { completed=List.of(); return Optional.of(completed); }
                        surveyingParcels = false;
                        beginFlood();
                    } else if (surfaces.hasNext()) {
                        samples++;
                        var surface = surfaces.next();
                        // Only the nearest candidates guide the walk. Once they are found, asking whether someone
                        // can stand on a farther one cannot change them, and that question is the costly part.
                        if (plots.isPresent()) { if (candidateInParcel(surface).isPresent()) suitable.add(surface); }
                        else if (candidateInParcel(surface).isPresent() && (observedCandidates.size() < limit
                                || observedCandidates.comparator().compare(surface, observedCandidates.last()) < 0)) {
                            if (geometry.knowsSupport(surface) && geometry.clearStation(surface)) {
                                observedCandidates.add(surface);
                                if (observedCandidates.size() > limit) observedCandidates.pollLast();
                            } else checks.merge("WORK_CONTACT_UNKNOWN_OR_BLOCKED", 1L, Long::sum);
                        }
                    } else {
                        samples++;
                        surfaces = surveyedGround(x, z).iterator();
                        if (++z > parcelMaxZ) { z = parcelMinZ; parcelColumnsRemain = ++x <= parcelMaxX; }
                    }
                } else if(!grid) {
                    if(surfaces.hasNext()) {
                        if(candidateInParcel(surfaces.next()).isPresent()) {
                            nearby=true;surfaces=Collections.emptyIterator();
                        }
                    } else if(offset<OFFSETS.length) {
                        var step=OFFSETS[offset++];var start=starts.get(startIndex);
                        surfaces=geometry.surfacesAt(start.x()+step[0],start.z()+step[1]).iterator();
                    } else if(nearby) beginFlood();
                    else if(++startIndex<starts.size())offset=0;
                    else grid=true;
                } else if(surfaces.hasNext()) {
                    if(++samples>SAMPLE_LIMIT) { surveyLimitReached=true;nearby=true;beginFlood();continue; }
                    var surface=surfaces.next();
                    candidateInParcel(surface).ifPresent(cell->accepted.put(surface,cell));
                } else if(x>search.origin().x()+radius) {
                    if(accepted.isEmpty()) { completed=List.of();return Optional.of(completed); }
                    beginFlood();
                } else if(!gridColumn) {
                    if(++samples>SAMPLE_LIMIT) { surveyLimitReached=true;nearby=true;beginFlood();continue; }
                    surfaces=geometry.surfacesAt(x,z).iterator();gridColumn=true;
                } else {
                    gridColumn=false;
                    if(++z>search.origin().z()+radius) { z=search.origin().z()-radius;x++; }
                }
            }
            return Optional.empty();
        }
        /** Whether someone can stand on a cell is the costly question, so it is asked only of the chosen plots. Ground that
         * fails it is withdrawn and the plots are compared again. */
        private void choosePlots() {
            if (plots.isEmpty()) return;
            List<SurfaceAnchor> chosen = List.of();
            for (int round = 0; round < 8; round++) {
                chosen = io.farfrontier.palemirror.frontier.v3.model.land.LandPlots.choose(plots.orElseThrow(), share, search.origin(), suitable, worked, need, limit);
                var refused = chosen.stream().filter(cell -> !workable(cell)).toList();
                if (refused.isEmpty()) break;
                refused.forEach(suitable::remove);
                chosen = chosen.stream().filter(suitable::contains).toList();
            }
            observedCandidates.addAll(chosen); plotted = !chosen.isEmpty();
            checks.put("PLOT_CELLS", (long) chosen.size());
            if (chosen.isEmpty()) suitable.stream().sorted(observedCandidates.comparator()).filter(this::workable).limit(limit).forEach(observedCandidates::add);
        }
        private boolean workable(SurfaceAnchor surface) {
            if (geometry.knowsSupport(surface) && geometry.clearStation(surface)) return true;
            checks.merge("WORK_CONTACT_UNKNOWN_OR_BLOCKED", 1L, Long::sum);
            return false;
        }
        /** Bread comes before order: with no land outside, or none that can be walked to, the town gives up its own.
         * A walk that merely ran out of budget proves neither and gets its redirected review first. */
        private boolean openTowns() {
            if (towns.isEmpty() || !redirect && walkLimitReached && checks.getOrDefault("WALK_TARGETS", 0L) > 1) return false;
            towns = List.of(); checks.put("TOWN_GROUND_OPENED", 1L);
            accepted.clear(); observedCandidates.clear(); suitable.clear();
            flood = null; plotted = false;
            beginParcelSurvey();
            return true;
        }
        private void beginParcelSurvey() {
            flood = null;
            surveyingParcels = true;
            surfaces = Collections.emptyIterator();
            pendingParcels = search.parcels().stream()
                    .sorted(Comparator.comparingLong(area -> SearchArea.distance(area, search.origin()))).iterator();
        }
        private List<SurfaceAnchor> surveyedGround(int x, int z) {
            var supplement = state.surveys().get(new Region(x >> 4, z >> 4));
            var ground = supplement != null ? supplement.groundAt(x, z)
                    : state.bootstrap().terrain().surveyedTerrain().orElseThrow().groundAt(x, z);
            if (ground.isEmpty()) {
                checks.merge("GROUND_COLUMN_UNKNOWN", 1L, Long::sum);
                return List.of();
            }
            return List.of(SurfaceAnchor.at(x, ground.getAsInt(), z));
        }
        private boolean hasParcelColumn() {
            if (parcelColumnsRemain) return true;
            if (!pendingParcels.hasNext()) return false;
            var extent = pendingParcels.next().extent();
            var centre = search.origin();
            x = Math.max(extent.min().x(), centre.x() - radius);
            parcelMaxX = Math.min(extent.max().x(), centre.x() + radius);
            parcelMinZ = Math.max(extent.min().z(), centre.z() - radius);
            parcelMaxZ = Math.min(extent.max().z(), centre.z() + radius);
            z = parcelMinZ;
            parcelColumnsRemain = true;
            return true;
        }
        private void beginFlood() {
            surfaces=Collections.emptyIterator();
            checks.put("WALK_TARGETS", (long) observedCandidates.size());
            var hints = redirect && !observedCandidates.isEmpty()
                    ? List.of(observedCandidates.stream().max(Comparator.comparingLong(observedCandidates.first()::manhattanDistance)).orElseThrow())
                    : List.copyOf(observedCandidates);
            if (redirect) checks.put("REDIRECTED_WALK", 1L);
            Comparator<SurfaceAnchor> guide = null;
            if (search.extended()) {
                // Guide reachability by observed agricultural candidates,
                // keeping the real farm approaches as origins.
                var distances = new HashMap<SurfaceAnchor, Long>();
                guide = Comparator.<SurfaceAnchor>comparingLong(surface -> hints.isEmpty() ? search.distance(surface)
                        : distances.computeIfAbsent(surface, from -> hints.stream().mapToLong(from::manhattanDistance).min().orElseThrow()))
                        .thenComparingLong(search.origin()::manhattanDistance);
            }
            flood=new ReachableSurfaceArea.Search(geometry,starts,search.origin(),radius,plotted?observedCandidates.size():nearby?limit:Math.min(limit,accepted.size()),
                    searchBudget,surface->{
                        if (plotted && !observedCandidates.contains(surface)) return false;
                        var cell=candidateInParcel(surface);
                        if(cell.isEmpty() || !geometry.clearStation(surface))return false;
                        accepted.put(surface,cell.orElseThrow());return true;
                    }, guide);
        }
        private Optional<FieldDevelopmentCell> candidateInParcel(SurfaceAnchor surface) {
            if (!search.permits(surface.support().offset(0, 1, 0))) {
                checks.merge("OUTSIDE_AVAILABLE_PARCEL", 1L, Long::sum);
                return Optional.empty();
            }
            if (yards.stream().anyMatch(yard -> yard.contains(surface.x(), surface.z()))) {
                checks.merge("FARM_YARD", 1L, Long::sum);
                return Optional.empty();
            }
            if (grove.contains(surface.x(), surface.z())) {
                checks.merge("GROVE_GROUND", 1L, Long::sum);
                return Optional.empty();
            }
            if (towns.stream().anyMatch(town -> town.contains(surface.x(), surface.z()))) {
                checks.merge("TOWN_GROUND", 1L, Long::sum);
                return Optional.empty();
            }
            if (state.yield(crop, surface.support().offset(0, 1, 0)) <= 0) {
                checks.merge("CLIMATE_UNSUITABLE_OR_UNKNOWN", 1L, Long::sum);
                return Optional.empty();
            }
            var soil = knowledge.at(surface.support());
            var space = knowledge.at(surface.support().offset(0, 1, 0));
            String reason = soil.isEmpty() || space.isEmpty() ? "GROUND_UNKNOWN"
                    : soil.orElseThrow().permission() != KnownBlockGeometry.Sample.Permission.PUBLIC
                        || space.orElseThrow().permission() != KnownBlockGeometry.Sample.Permission.PUBLIC ? "PROTECTED"
                    : ResourceFieldCycle.Soil.fromBlock(soil.orElseThrow().block().kind()) == null ? "SOIL_UNSUITABLE"
                    : !FieldDevelopmentCell.open(space.orElseThrow().block(), state.clearsCover()) ? "CROP_SPACE_OCCUPIED"
                    : !lit(surface.support().offset(0, 1, 0)) ? "UNDER_TREES" : "SUITABLE";
            checks.merge(reason, 1L, Long::sum);
            if (!reason.equals("SUITABLE")) return Optional.empty();
            if (suitableExamples.size() < 16) suitableExamples.add(surface);
            return Optional.of(new FieldDevelopmentCell(surface, soil.orElseThrow(), space.orElseThrow()));
        }
    }
    private static Optional<FieldDevelopmentCell> candidate(Input state,ResourceSiteKind cropKind,KnownBlockGeometry<NavigationBlockState> knowledge, SurfaceAnchor surface) {
        if(state.yield(cropKind,surface.support().offset(0,1,0))<=0)return Optional.empty();
        var soil = knowledge.at(surface.support()); var crop = knowledge.at(surface.support().offset(0, 1, 0));
        if (soil.isPresent() && crop.isPresent() && FieldDevelopmentCell.suitable(soil.orElseThrow(), crop.orElseThrow(), state.clearsCover())
                && state.lit(knowledge, surface.support().offset(0, 1, 0))) {
            return Optional.of(new FieldDevelopmentCell(surface, soil.orElseThrow(), crop.orElseThrow()));
        }
        return Optional.empty();
    }
    /** Complete horizontal read footprint of the shared area search, including
     * every initial station and the adjacent support/body-clearance columns.
     * Regional tokens already include the geometry provider's shape dependencies. */
    private static Set<Region>
            regions(SearchArea search, Origin source) {
        var starts=source.starts();
        var origin = search.origin();
        int radius = search.radius() + 1;
        var regions = new HashSet<Region>();
        for (int x = Math.floorDiv(origin.x() - radius, 16); x <= Math.floorDiv(origin.x() + radius, 16); x++)
            for (int z = Math.floorDiv(origin.z() - radius, 16); z <= Math.floorDiv(origin.z() + radius, 16); z++)
                regions.add(new Region(x, z));
        for (var start : starts) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            regions.add(new Region(Math.floorDiv(start.x() + dx, 16), Math.floorDiv(start.z() + dz, 16)));
        return Set.copyOf(regions);
    }
    private static Optional<Origin> origin(Input state,SubjectId home,List<ResourceSite> fields,PedestrianRouteGeometry geometry) {
        var facility = fields.isEmpty() ? Optional.<SubjectId>empty() : Optional.of(fields.getFirst().facilityId());
        return FrontierWorldStateSupport.settlement(state.bootstrap(), home).structures().stream()
                .filter(farm -> farm.kind() == StructureKind.FARM && facility.map(farm.id()::equals).orElse(true)
                        && FacilityFunctionAvailability.mayUse(state.geometry(), farm.id()))
                .sorted(Comparator.comparing(SettlementStructure::id)).map(farm -> {
                    var exits = FrontierTraversalPlan.facilityPorts(farm).stream().flatMap(port -> port.exteriorApproach().stream());
                    var established = fields.stream().filter(field -> field.facilityId().equals(farm.id()))
                            .flatMap(field -> field.layout().cells().stream()).map(ResourceFieldLayout.Cell::workstation);
                    var starts = java.util.stream.Stream.concat(exits, established).distinct().filter(geometry::clearStation).toList();
                    return starts.isEmpty() ? Optional.<Origin>empty() : Optional.of(new Origin(farm.id(), starts));
                }).flatMap(Optional::stream).findFirst();
    }
    static Survey survey(FrontierWorldState state, SubjectId home, List<ResourceSite> fields, int limit) {
        return survey(Input.snapshot(state), home, fields, limit);
    }
    static Survey survey(FrontierWorldState state, SubjectId home, ResourceSiteKind crop, List<ResourceSite> fields, int limit) {
        return survey(Input.snapshot(state), home, crop, fields, limit);
    }
    static Preparation prepare(FrontierWorldState state, SubjectId home, ResourceSiteKind crop, List<ResourceSite> fields, int limit) {
        return prepare(Input.snapshot(state), home, crop, fields, limit);
    }
    static List<FieldDevelopmentCell> read(FrontierWorldState state, SubjectId home, List<ResourceSite> fields, int limit) {
        return survey(state, home, fields, limit).cells();
    }
    static List<FieldDevelopmentCell> read(FrontierWorldState state, SubjectId home, ResourceSiteKind crop, List<ResourceSite> fields, int limit) {
        return survey(state, home, crop, fields, limit).cells();
    }
    private FieldDevelopmentLand() { }
}
