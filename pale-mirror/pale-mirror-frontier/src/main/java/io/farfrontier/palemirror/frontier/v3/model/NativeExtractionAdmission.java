package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Economic admission into the existing extraction owner, using actual surveyed source and shared route proof. */
public final class NativeExtractionAdmission {
    private NativeExtractionAdmission() { }
    /** A negative selection is explicit; a rejected read proof is never absence. */
    public record Selection(Optional<NativeExtractionSiteOpened> proposal) {
        public Selection { Objects.requireNonNull(proposal); }
    }
    private record Request(Set<String> requested,Map<String,io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority> priorities) {
        private Request { requested=Set.copyOf(requested);priorities=Map.copyOf(priorities); }
    }
    private record Inputs(List<Object> values) { private Inputs { values=List.copyOf(values); } }
    public static final class Prepared {
        private final FrontierBootstrap bootstrap;
        private final SubjectId home;
        private final long at;
        private final Request request;
        private final Optional<Inputs> inputs;
        private final Selection selection;
        private final boolean routeRead;
        private Prepared(Preparation preparation,Optional<NativeExtractionSiteOpened> proposal) {
            bootstrap=preparation.state.bootstrap();home=preparation.home;at=preparation.at;
            request=preparation.request;inputs=preparation.inputs;selection=new Selection(proposal);routeRead=preparation.routeRead;
        }
        public Optional<Selection> select(FrontierWorldState current,SubjectId owner,long now) {
            if(inputs.isEmpty() || !owner.equals(home) || current.bootstrap()!=bootstrap || now<at
                    || !request.equals(request(current,home,now))
                    || !request.requested().isEmpty() && !inputs.orElseThrow().equals(inputs(current,home,routeRead)))return Optional.empty();
            return Optional.of(selection);
        }
    }
    /** CPU progress belongs to one unfinished owner preparation. Cheap targets
     * share a bounded CPU slice; an unresolved route retains its existing
     * routing owner and cannot become a completed negative selection. */
    public static final class Preparation {
        private static final List<FacilityFacing> OUTWARD=List.of(FacilityFacing.NORTH,FacilityFacing.EAST,FacilityFacing.SOUTH,FacilityFacing.WEST);
        private final FrontierWorldState state;
        private final SubjectId home;
        private final long at;
        private final Request request;
        private Optional<Inputs> inputs=Optional.empty();
        private final boolean conditional;
        private boolean routeRead;
        private final List<NativeMineralProspects.Prospect> candidates;
        private int candidate, direction, distance=1;
        private Prepared completed;
        private Preparation(FrontierWorldState state,SubjectId home,long at,boolean conditional) {
            if(at<0)throw new IllegalArgumentException("negative native opening instant");
            FrontierWorldStateSupport.settlement(state.bootstrap(),home);
            this.state=state;this.home=home;this.at=at;request=request(state,home,at);
            this.conditional=conditional;
            if(request.requested().isEmpty())candidates=List.of();
            else {
                candidates=NativeMineralProspects.read(state,home).stream().filter(prospect->request.requested().contains(prospect.material().id()))
                        .sorted(Comparator.comparing((NativeMineralProspects.Prospect prospect)->request.priorities().get(prospect.material().id())).thenComparingLong(NativeMineralProspects.Prospect::cost)
                            .thenComparingInt(prospect->prospect.source().x()).thenComparingInt(prospect->prospect.source().z())).toList();
            }
        }
        public Optional<Prepared> advance() {
            if(completed!=null)return Optional.of(completed);
            if(candidate>=candidates.size())return finish(Optional.empty());
            var budget=PreparationSliceBudget.bounded(256);
            while(budget.tryAcquire()) {
                var prospect=candidates.get(candidate);
                if(!state.siteUses().available(prospect.area(),SiteUseState.Kind.EXTRACTION,home)) {
                    candidate++;direction=0;distance=1;
                    if(candidate>=candidates.size())return finish(Optional.empty());
                    continue;
                }
                var outward=OUTWARD.get(direction);int step=distance;
                Optional<NativeExtractionSiteOpened> opening=Optional.empty();
                var source=prospect.source();int x=source.x()+outward.x()*step,z=source.z()+outward.z()*step;
                var survey=state.bootstrap().terrain().surveyedTerrain().orElseThrow();var height=survey.data().groundAt(x,z);
                if(height.isPresent() && height.getAsInt()==source.y()+step-2) {
                    var target=new NativeMineralTarget(prospect.area(),prospect.material().id(),source,outward,new SurfaceAnchor(new BlockPosition(x,height.getAsInt(),z)));
                    opening=admit(target);
                }
                if(++distance>state.bootstrap().ruleset().extraction().nativeSources().orElseThrow().maximumInitialDepth()+2) {
                    distance=1;if(++direction==OUTWARD.size()) { direction=0;candidate++; }
                }
                if(opening.isPresent() || candidate>=candidates.size())return finish(opening);
            }
            return Optional.empty();
        }
        private Optional<Prepared> finish(Optional<NativeExtractionSiteOpened> opening) {
            inputs=conditional?Optional.of(request.requested().isEmpty()?new Inputs(List.of()):inputs(state,home,routeRead)):Optional.empty();
            completed=new Prepared(this,opening);return Optional.of(completed);
        }
        private Optional<NativeExtractionSiteOpened> admit(NativeMineralTarget target) {
            var policy=state.bootstrap().ruleset().extraction().nativeSources();
            var local=state.extractionSites().depositsIn(home);
            var survey=state.bootstrap().terrain().surveyedTerrain().orElseThrow();
            var plan=NativeMiningBlueprint.compile(state,home,target);if(plan.isEmpty())return Optional.empty();
            boolean declaring=local.size()<policy.orElseThrow().maximumSitesPerSettlement();
            var retained=declaring?Optional.<ExtractionDeposit>empty():local.stream().sorted(Comparator.comparing(value->value.site().id()))
                    .filter(value->canAppend(state,value,plan.orElseThrow().layout())).findFirst();
            if(!declaring && retained.isEmpty())return Optional.empty();
            var site=declaring?new SubjectId(home.value()+"/native-mine/"+(local.size()+1)):retained.orElseThrow().site().id();
            var operation=declaring?NativeExtractionSiteOpened.Operation.DECLARE:NativeExtractionSiteOpened.Operation.APPEND_FACE;
            long predecessor=declaring?0:retained.orElseThrow().development().revision();
            var departures=state.bootstrap().settlements().stream().filter(value->value.id().equals(home)).findFirst().orElseThrow().structures().stream()
                    .flatMap(facility->FrontierTraversalPlan.facilityPorts(facility).stream().flatMap(port->port.exteriorApproach().stream())
                        .map(surface->Map.entry(facility.id(),surface)))
                    .distinct().sorted(Comparator.<Map.Entry<SubjectId,SurfaceAnchor>>comparingLong(value->value.getValue().manhattanDistance(target.entrance()))
                        .thenComparing(Map.Entry::getKey).thenComparingInt(value->value.getValue().x()).thenComparingInt(value->value.getValue().z())).toList();
            for(var departure:departures) {
                routeRead=true;
                var access=KnownPedestrianRouteKnowledge.forSettlement(state,home,List.of()).accessSelection(departure.getValue());
                if(!access.reachable(target.entrance())) { access.awaitUnresolved();continue; }
                var origin=new ExtractionOrigin.Surveyed(survey.producer(),state.bootstrap().worldId(),survey.data().sha256(),target);
                return Optional.of(new NativeExtractionSiteOpened(operation,predecessor,site,home,origin,
                        state.siteUses().revision(),NativeMiningBlueprint.signature(plan.orElseThrow()),plan.orElseThrow().areas(),departure.getKey(),departure.getValue(),access.receipt(Set.of(target.entrance()))));
            }
            return Optional.empty();
        }
    }
    public static Preparation prepare(FrontierWorldState state,SubjectId home,long at) {
        return new Preparation(state,home,at,true);
    }
    public static Optional<NativeExtractionSiteOpened> proposal(FrontierWorldState state,SubjectId home,long tick) {
        var preparation=new Preparation(state,home,tick,false);
        Optional<Prepared> completed;
        do { completed=preparation.advance(); }while(completed.isEmpty());
        return completed.orElseThrow().selection.proposal();
    }
    private static Request request(FrontierWorldState state,SubjectId home,long tick) {
        var policy=state.bootstrap().ruleset().extraction().nativeSources();if(policy.isEmpty())return new Request(Set.of(),Map.of());
        var local=state.extractionSites().depositsIn(home);

        var requested=new HashSet<String>();
        var commodities=state.bootstrap().ruleset().goodsTrade().policies().get(GoodsPolicyKind.PUBLIC_SETTLEMENT).stream()
                .map(GoodsTradeRules.Commodity::itemKind).collect(java.util.stream.Collectors.toSet());
        for(var material:policy.orElseThrow().materials()) for(var output:material.coldOutput())
            if(commodities.contains(output.itemKind()) && ProductionStockDemand.read(state,home,output.itemKind(),tick).requested()
                    && local.stream().noneMatch(deposit->deposit.site().layout().cells().stream().anyMatch(cell->
                        deposit.cells().get(cell.id()).disposition()==ExtractionDeposit.Disposition.PRESENT
                        && cell.definition().coldOutput().stream().anyMatch(product->product.itemKind().equals(output.itemKind()))))) requested.add(material.id());
        if(requested.isEmpty())return new Request(Set.of(),Map.of());
        var products=policy.orElseThrow().materials().stream().filter(material->requested.contains(material.id()))
                .flatMap(material->material.coldOutput().stream()).map(BlockExtraction.Output::itemKind).collect(java.util.stream.Collectors.toSet());
        var productPriorities=ProductionResourcePriorities.read(state,home,products,Optional.empty(),tick);
        var priorities=new HashMap<String,io.farfrontier.palemirror.frontier.v3.model.supply.SupplyPriority>();
        for(var material:policy.orElseThrow().materials())if(requested.contains(material.id()))priorities.put(material.id(),
                material.coldOutput().stream().map(output->productPriorities.get(output.itemKind())).min(Comparator.naturalOrder()).orElseThrow());
        return new Request(requested,priorities);
    }
    private static Inputs inputs(FrontierWorldState state,SubjectId home,boolean routeRead) {
        if(state.bootstrap().ruleset().extraction().nativeSources().isEmpty())return new Inputs(List.of());
        var policy=state.bootstrap().ruleset().extraction().nativeSources().orElseThrow();
        var origin=FrontierWorldStateSupport.settlement(state.bootstrap(),home).anchor();
        int reach=Math.addExact(policy.prospectRadius(),Math.addExact(policy.maximumInitialDepth(),4));
        var regions=new HashSet<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region>();
        for(int x=Math.floorDiv(origin.x()-reach,16);x<=Math.floorDiv(origin.x()+reach,16);x++)
            for(int z=Math.floorDiv(origin.z()-reach,16);z<=Math.floorDiv(origin.z()+reach,16);z++)
                regions.add(new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(x,z));
        return new Inputs(List.of(state.siteUses(),state.extractionSites().depositsIn(home),state.replicaCustody().custodyByScope(),
                new DevelopmentGroundKnowledge(state).regionalReadVersion(regions).orElseThrow(),state.navigationGeometry().definitions(),
                routeRead?Optional.of(KnownPedestrianRouteKnowledge.forSettlement(state,home,List.of()).geometry().version()):Optional.empty()));
    }
    static boolean canAppend(FrontierWorldState state,ExtractionDeposit deposit,ExtractionLayout addition) {
        if(!(deposit.site().origin() instanceof ExtractionOrigin.Surveyed)
                || deposit.site().layout().cells().size()+addition.cells().size()>state.bootstrap().ruleset().extraction().nativeSources().orElseThrow().maximumCellsPerSite())return false;
        for(var region:addition.worksitePositions().keySet()) {
            var lease=state.replicaCustody().custodyByScope().get(new ExtractionRegion(deposit.site().id(),region.x(),region.z()).scopeId());
            if(lease!=null && lease.live())return false;
        }
        return true;
    }
    private static boolean selectionCurrent(FrontierWorldState state,NativeExtractionSiteOpened event,int count) {
        return switch(event.operation()) {
            case DECLARE -> event.expectedSiteRevision()==0 && count<state.bootstrap().ruleset().extraction().nativeSources().orElseThrow().maximumSitesPerSettlement()
                    && event.siteId().equals(new SubjectId(event.home().value()+"/native-mine/"+(count+1)));
            case APPEND_FACE -> Optional.ofNullable(state.extractionSites().deposits().get(event.siteId())).filter(value->value.site().settlementId().equals(event.home())
                    && value.site().origin() instanceof ExtractionOrigin.Surveyed && value.development().revision()==event.expectedSiteRevision()).isPresent();
        };
    }
    public static FrontierWorldState apply(FrontierWorldState state,SubjectId subject,NativeExtractionSiteOpened event,long tick) {
        var policy=state.bootstrap().ruleset().extraction().nativeSources().orElseThrow();
        var survey=state.bootstrap().terrain().surveyedTerrain().orElseThrow();var origin=event.origin();
        var local=state.extractionSites().depositsIn(event.home());
        if(!subject.equals(event.siteId()) || !selectionCurrent(state,event,local.size()) || state.siteUses().revision()!=event.landRevision()
                || origin.producer()!=survey.producer() || !origin.worldId().equals(state.bootstrap().worldId())
                || !origin.terrainSha256().equals(survey.data().sha256())) throw new IllegalArgumentException("stale or foreign native mineral admission");
        var material=policy.materials().stream().filter(value->value.id().equals(origin.target().materialId())).findFirst().orElseThrow();
        if(material.coldOutput().stream().noneMatch(output->ProductionStockDemand.read(state,event.home(),output.itemKind(),tick).requested()))
            throw new IllegalArgumentException("native mine lacks current economic demand");
        var plan=NativeMiningBlueprint.compile(state,event.home(),origin.target()).orElseThrow(()->new IllegalArgumentException("native mineral geometry no longer permits selected plan"));
        var facility=state.bootstrap().settlements().stream().filter(value->value.id().equals(event.home())).findFirst().orElseThrow().structures().stream()
                .filter(value->value.id().equals(event.departureFacility())).findFirst().orElseThrow();
        if(!NativeMiningBlueprint.signature(plan).equals(event.planSha256()) || !plan.areas().equals(event.areas()) || FrontierTraversalPlan.facilityPorts(facility).stream()
                .flatMap(port->port.exteriorApproach().stream()).noneMatch(event.departure()::equals))
            throw new IllegalArgumentException("native mine lost selected land or public departure");
        KnownPedestrianRouteKnowledge.forSettlement(state,event.home(),List.of()).requireAccess(event.access(),event.departure(),Set.of(origin.target().entrance()));
        var land=state.siteUses();var operation=new SiteUseState.Operation(SiteUseState.Kind.EXTRACTION,event.siteId());
        for(var area:event.areas().stream().sorted().toList())land=land.admit(operation,area,event.home());
        if(event.operation()==NativeExtractionSiteOpened.Operation.APPEND_FACE) {
            var prior=state.extractionSites().deposits().get(event.siteId());
            if(!canAppend(state,prior,plan.layout()))throw new IllegalArgumentException("native face append crosses live physical custody or source budget");
            var following=prior.extend(event.expectedSiteRevision(),NativeMiningBlueprint.append(prior.site().layout(),plan.layout()));
            return state.withChanges(FrontierWorldStateUpdate.begin().siteUses(land).extractionSites(state.extractionSites().extend(prior,following)));
        }
        var site=new ExtractionSite(event.siteId(),event.home(),plan.layout(),Set.of(),origin);
        var roots=site.layout().cells().stream().filter(cell->cell.prerequisites().isEmpty()).map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet());
        return state.withChanges(FrontierWorldStateUpdate.begin().siteUses(land).extractionSites(state.extractionSites().declare(ExtractionDeposit.initial(site,roots))));
    }
}
