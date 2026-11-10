package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import java.util.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteGeometry;

/** Agriculture's suitability predicate over shared geometry and reachable-area discovery. No mutation or forced chunks. */
final class FieldDevelopmentLand {
    private record Origin(SubjectId facilityId,List<SurfaceAnchor> starts) {
        private Origin { Objects.requireNonNull(facilityId);starts=List.copyOf(starts);if(starts.isEmpty())throw new IllegalArgumentException("field origin lacks a declared approach"); }
    }
    private record Query(SubjectId home,ResourceSiteKind crop, int limit) { }
    private record Facts(FrontierBootstrap bootstrap, List<ResourceSite> fields, Origin origin,
            Object geometryVersion,
            Optional<PedestrianGeometryRevision> regional,
            Set<Region> regions,
            KnownBlockReadWitness<NavigationBlockState> blocks, List<FieldDevelopmentCell> cells) { }
    private static final int MAX_ENTRIES = SimulationCapacity.MAX_SETTLEMENTS * 2, MAX_QUERY_READS = 16_384, MAX_RETAINED_READS = 131_072;
    private static final Map<Query, Facts> LAND = new LinkedHashMap<>(16, .75f, true);
    private static int retainedReads;
    /** Opaque reachability/suitability result tied to one exact immutable world input. */
    static final class Survey {
        private final FrontierWorldState state; private final SubjectId home;private final ResourceSiteKind crop;
        private final List<ResourceSite> fields; private final List<FieldDevelopmentCell> cells;private final Optional<Origin> origin;
        private final Optional<Facts> evidence;
        private final List<io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area> availableAreas;
        private final int limit;
        private Survey(FrontierWorldState state, SubjectId home,ResourceSiteKind crop, List<ResourceSite> fields, List<FieldDevelopmentCell> cells, Optional<Origin> origin) {
            this(state,home,crop,fields,cells,origin,Optional.empty(),-1);
        }
        private Survey(FrontierWorldState state, SubjectId home,ResourceSiteKind crop, List<ResourceSite> fields,
                List<FieldDevelopmentCell> cells, Optional<Origin> origin, Optional<Facts> evidence, int limit) {
            this.state = state; this.home = home;this.crop=crop; this.fields = List.copyOf(fields); this.cells = List.copyOf(cells);this.origin=origin;
            this.evidence=evidence;this.limit=limit;this.availableAreas=limit==0?List.of():availableAreas(state,home);
        }
        ResourceSiteKind crop() { return crop; }
        List<FieldDevelopmentCell> cells() { return cells; }
        SubjectId facilityId() { return origin.orElseThrow(()->new IllegalArgumentException("land survey lacks a facility origin")).facilityId(); }
        Survey select(List<FieldDevelopmentCell> selected) {
            if (!new HashSet<>(cells).containsAll(selected) || new HashSet<>(selected).size() != selected.size())
                throw new IllegalArgumentException("land selection contains unsurveyed or duplicate cells");
            return new Survey(state, home,crop, fields, selected,origin,evidence,limit);
        }
        /** A completed private selection may refresh evidence, never retain its
         * old exact admission. Incomplete/no-origin surveys keep the existing
         * exact owner path rather than pretending to prove a negative. */
        boolean supportsConditionalAdmission() { return limit == 0 || evidence.isPresent(); }
        Optional<Survey> refresh(FrontierWorldState current, SubjectId owner, List<ResourceSite> sourceFields) {
            if (state.bootstrap()!=current.bootstrap() || !home.equals(owner) || !fields.equals(sourceFields)
                    || limit!=0 && !availableAreas.equals(availableAreas(current,home))) return Optional.empty();
            if (limit == 0) return Optional.of(new Survey(current,home,crop,sourceFields,List.of(),Optional.empty(),Optional.empty(),0));
            if (evidence.isEmpty()) return Optional.empty();
            var proof=evidence.orElseThrow();
            var geometry=KnownPedestrianRouteKnowledge.forSettlement(current,home,List.of()).geometry();
            var currentOrigin=origin(current,home,sourceFields,geometry);
            if (!origin.equals(currentOrigin)) return Optional.empty();
            var regional=geometry.regionalRevision();
            boolean sameGeometry=regional.isPresent() && proof.regional().isPresent()
                    ? regional.orElseThrow().matches(proof.regional().orElseThrow(),proof.regions())
                    : Objects.equals(geometry.version(),proof.geometryVersion());
            var knowledge=new DevelopmentGroundKnowledge(current);
            if (!sameGeometry || !proof.blocks().matches(knowledge)) return Optional.empty();
            var fresh=new ArrayList<FieldDevelopmentCell>(cells.size());
            for (var cell:cells) {
                var value=candidate(current.bootstrap(),crop,knowledge,cell.support());
                if(value.isEmpty() || current.siteUses().candidate(home,
                        io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,cell.crop()).isEmpty())
                    return Optional.empty();
                fresh.add(value.orElseThrow());
            }
            return Optional.of(new Survey(current,home,crop,sourceFields,fresh,currentOrigin,evidence,limit));
        }
        void require(FrontierWorldState current, SubjectId owner, List<ResourceSite> sourceFields) {
            if (state != current || !home.equals(owner) || !fields.equals(sourceFields))
                throw new IllegalArgumentException("land admission has stale or foreign survey evidence");
        }
    }
    static Survey survey(FrontierWorldState state,SubjectId home,List<ResourceSite> fields,int limit) {
        return survey(state,home,state.bootstrap().ruleset().fields().cultivationCrop(),fields,limit);
    }
    static Survey survey(FrontierWorldState state, SubjectId home,ResourceSiteKind cropKind, List<ResourceSite> fields, int limit) {
        if (fields.stream().map(ResourceSite::id).distinct().count() != fields.size()
                || fields.stream().anyMatch(field -> field.kind()!=cropKind || !field.settlementId().equals(home)
                    || !field.equals(state.resourceSite(field.id()))))
            throw new IllegalArgumentException("field survey has stale or foreign declared sources");
        if (limit <= 0) return new Survey(state, home,cropKind, fields, List.of(),Optional.empty(),Optional.empty(),0);
        var knowledge = new DevelopmentGroundKnowledge(state);
        var geometry = KnownPedestrianRouteKnowledge.forSettlement(state, home, List.of()).geometry();
        var origin=origin(state,home,fields,geometry);
        if(origin.isEmpty())return new Survey(state,home,cropKind,fields,List.of(),Optional.empty());
        var selectedOrigin=origin.orElseThrow();
        var start=selectedOrigin.starts().getFirst();int radius=state.bootstrap().ruleset().fields().cultivation().orElseThrow().searchRadius();
        var use=io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION;
        boolean localArea=state.siteUses().areas().values().stream().anyMatch(area->area.kind()==use
                && state.siteUses().available(area.id(),use,home)
                && area.extent().min().x()<=start.x()+radius && area.extent().max().x()>=start.x()-radius
                && area.extent().min().z()<=start.z()+radius && area.extent().max().z()>=start.z()-radius);
        if(!localArea)return new Survey(state,home,cropKind,fields,List.of(),origin);
        var query = new Query(home,cropKind, limit);
        Facts retained;
        synchronized (LAND) { retained = LAND.get(query); }
        List<FieldDevelopmentCell> cells;
        Optional<Facts> evidence=Optional.empty();
        var currentRegional = geometry.regionalRevision();
        boolean sameGeometry = retained != null && (currentRegional.isPresent() && retained.regional().isPresent()
                ? currentRegional.orElseThrow().matches(retained.regional().orElseThrow(), retained.regions())
                : Objects.equals(geometry.version(), retained.geometryVersion()));
        if (retained != null && retained.bootstrap() == state.bootstrap()
                && retained.fields().equals(fields) && retained.origin().equals(selectedOrigin)
                && sameGeometry && retained.blocks().matches(knowledge)) {
            // Only selection facts are reused. Refresh each admitted sample's
            // revision from this exact state; old observation metadata cannot
            // become permission for new development.
            cells = retained.cells().stream().map(cell -> {
                var fresh = candidate(state.bootstrap(),cropKind,knowledge, cell.support()).orElseThrow();
                return fresh.equals(cell) ? cell : fresh;
            }).toList();
            evidence=Optional.of(retained);
        } else {
            // This is the complete possible ground/clearance query envelope,
            // including every seed and adjacent body columns. Regional source
            // tokens avoid dropping a large survey's proof at the point-read
            // ceiling; providers without them retain that unchanged ceiling.
            var footprint = regions(state, selectedOrigin);
            var regionalBlocks=KnownBlockReadWitness.regional(knowledge,footprint);
            var reads = new KnownBlockReadWitness.Recorder<NavigationBlockState>(knowledge, MAX_QUERY_READS);
            cells = discover(state,cropKind, selectedOrigin, limit, regionalBlocks.isPresent()?knowledge:reads, geometry);
            var complete = regionalBlocks.or(reads::completed);
            if (complete.isPresent()) {
                var facts = new Facts(state.bootstrap(), List.copyOf(fields), selectedOrigin, currentRegional.isPresent() ? null : geometry.version(),
                        currentRegional.map(revision -> revision.restrictedTo(footprint)), footprint, complete.orElseThrow(), cells);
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
        }
        // Reuse only immutable facts. The admission proof is freshly tied to this
        // exact world state; cached land never grants stale development authority.
        return new Survey(state, home,cropKind, fields, cells.stream().filter(cell -> state.siteUses().candidate(home,
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION, cell.crop()).isPresent()).toList(),origin,evidence,limit);
    }
    private static List<io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area> availableAreas(FrontierWorldState state,SubjectId home) {
        var kind=io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION;
        return state.siteUses().areas().values().stream().filter(area->area.kind()==kind
                && state.siteUses().available(area.id(),kind,home))
                .sorted(Comparator.comparing(io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Area::id)).toList();
    }
    static List<FieldDevelopmentCell> read(FrontierWorldState state, SubjectId home, List<ResourceSite> fields, int limit) {
        return survey(state, home, fields, limit).cells();
    }
    static List<FieldDevelopmentCell> read(FrontierWorldState state,SubjectId home,ResourceSiteKind crop,List<ResourceSite> fields,int limit) {
        return survey(state,home,crop,fields,limit).cells();
    }
    private static List<FieldDevelopmentCell> discover(FrontierWorldState state,ResourceSiteKind cropKind, Origin source, int limit,
            KnownBlockGeometry<NavigationBlockState> knowledge, PedestrianRouteGeometry geometry) {
        var rules = state.bootstrap().ruleset().fields().cultivation().orElseThrow();
        var starts=source.starts();
        // Suitability is cheaper than a body-clearance flood. An entirely rocky
        // search area needs no reachability calculation. This is only a negative
        // filter: every admitted candidate still passes the shared walking graph.
        var accepted = new HashMap<SurfaceAnchor, FieldDevelopmentCell>();
        var origin = starts.getFirst();
        boolean nearby = false;
        for (var start : starts) {
            for (int[] offset : new int[][]{{-1, 0}, {0, -1}, {0, 1}, {1, 0}})
                for (var surface : geometry.surfacesAt(start.x() + offset[0], start.z() + offset[1]))
                    if (candidate(state.bootstrap(),cropKind,knowledge, surface).isPresent()) { nearby = true; break; }
            if (nearby) break;
        }
        // Preserve the cheap early exit for fertile fields; a complete suitability
        // scan is useful only when the immediate frontier offers no land.
        if (!nearby) {
            int samples = 0;
            survey:
            for (int x = origin.x() - rules.searchRadius(); x <= origin.x() + rules.searchRadius(); x++)
                for (int z = origin.z() - rules.searchRadius(); z <= origin.z() + rules.searchRadius(); z++) {
                    if (++samples > 65536) { nearby = true; break survey; }
                    for (var surface : geometry.surfacesAt(x, z)) {
                        if (++samples > 65536) { nearby = true; break survey; }
                        candidate(state.bootstrap(),cropKind,knowledge, surface).ifPresent(cell -> accepted.put(surface, cell));
                    }
                }
            // Exhaustion is unknown, not proof of unsuitable land.
            if (!nearby && accepted.isEmpty()) return List.of();
        }
        int selectedLimit = nearby ? limit : Math.min(limit, accepted.size());
        var result = ReachableSurfaceArea.select(geometry, starts, origin, rules.searchRadius(), selectedLimit,
                Math.min(65536, Math.multiplyExact(rules.maximumCells(), 4)), surface -> {
                    var cell = candidate(state.bootstrap(),cropKind,knowledge, surface);
                    if (cell.isEmpty() || !geometry.clearStation(surface)) return false;
                    accepted.put(surface, cell.orElseThrow()); return true;
                });
        return result.selected().stream().map(accepted::get).toList();
    }
    private static Optional<FieldDevelopmentCell> candidate(FrontierBootstrap bootstrap,ResourceSiteKind cropKind,KnownBlockGeometry<NavigationBlockState> knowledge, SurfaceAnchor surface) {
        if(FieldAgronomy.yield(bootstrap,cropKind,surface.support().offset(0,1,0))<=0)return Optional.empty();
        var soil = knowledge.at(surface.support()); var crop = knowledge.at(surface.support().offset(0, 1, 0));
        if (soil.isPresent() && crop.isPresent() && FieldDevelopmentCell.suitable(soil.orElseThrow(), crop.orElseThrow())) {
            return Optional.of(new FieldDevelopmentCell(surface, soil.orElseThrow(), crop.orElseThrow()));
        }
        return Optional.empty();
    }
    /** Complete horizontal read footprint of the shared area search, including
     * every initial station and the adjacent support/body-clearance columns.
     * Regional tokens already include the geometry provider's shape dependencies. */
    private static Set<Region>
            regions(FrontierWorldState state, Origin source) {
        var starts=source.starts();
        var origin = starts.getFirst();
        int radius = state.bootstrap().ruleset().fields().cultivation().orElseThrow().searchRadius() + 1;
        var regions = new HashSet<Region>();
        for (int x = Math.floorDiv(origin.x() - radius, 16); x <= Math.floorDiv(origin.x() + radius, 16); x++)
            for (int z = Math.floorDiv(origin.z() - radius, 16); z <= Math.floorDiv(origin.z() + radius, 16); z++)
                regions.add(new Region(x, z));
        for (var start : starts) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            regions.add(new Region(Math.floorDiv(start.x() + dx, 16), Math.floorDiv(start.z() + dz, 16)));
        return Set.copyOf(regions);
    }
    private static Optional<Origin> origin(FrontierWorldState state,SubjectId home,List<ResourceSite> fields,PedestrianRouteGeometry geometry) {
        if(!fields.isEmpty()) {
            var facility=fields.getFirst().facilityId();
            var starts=fields.stream().filter(field->field.facilityId().equals(facility)).flatMap(field->field.layout().cells().stream())
                    .map(ResourceFieldLayout.Cell::workstation).distinct().toList();
            return Optional.of(new Origin(facility,starts));
        }
        // Admission discovers an eligible real farm. Continuation retains its exact relationship in the declaration.
        return FrontierWorldStateSupport.settlement(state.bootstrap(),home).structures().stream()
                .filter(farm->farm.kind()==StructureKind.FARM && FacilityFunctionAvailability.mayUse(state,farm.id()))
                .sorted(Comparator.comparing(SettlementStructure::id)).map(farm->{
                    var starts=FrontierTraversalPlan.facilityPorts(farm).stream().flatMap(port->port.exteriorApproach().stream())
                            .distinct().filter(geometry::clearStation).toList();
                    return starts.isEmpty()?Optional.<Origin>empty():Optional.of(new Origin(farm.id(),starts));
                }).flatMap(Optional::stream).findFirst();
    }
    private FieldDevelopmentLand() { }
}
