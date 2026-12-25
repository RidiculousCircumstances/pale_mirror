package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import java.util.*;

/** Finite counterfactual work graphs over known native blocks. Read-only capacity, never registered sites, stock or rights. */
final class NativeMineralOptions {
    private record NavigationFacts(Map<io.farfrontier.palemirror.frontier.v3.model.BlockPosition,io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation> cells,
            Map<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBlockState,io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationObservation> definitions) { }
    private static final ImmutableInputView<List<ExtractionSite>> DECLARATIONS=new ImmutableInputView<>();
    private static final ImmutableKeyedInputView<SubjectId,Set<BlockExtraction.Definition>> PRESENT=new ImmutableKeyedInputView<>(64);
    private static final ImmutableInputView<NavigationFacts> NAVIGATION=new ImmutableInputView<>();
    private static final ImmutableInputView<Set<PhysicalCustodyLease>> SOURCE_CUSTODY=new ImmutableInputView<>();
    private static final ImmutableKeyedInputView<SubjectId,List<ExtractionDeposit>> OPTIONS=new ImmutableKeyedInputView<>(64);
    static List<ExtractionDeposit> read(FrontierWorldState state,SubjectId home) {
        var policy=state.bootstrap().ruleset().extraction().nativeSources();if(policy.isEmpty())return List.of();
        var declarations=DECLARATIONS.getPublished(List.of(state.bootstrap(),state.extractionSites().deposits()),()->
                state.extractionSites().deposits().values().stream().sorted(Comparator.comparing(value->value.site().id())).map(ExtractionDeposit::site).toList());
        var present=PRESENT.getPublished(state.bootstrap(),home,List.of(state.extractionSites().depositsIn(home)),()->
                state.extractionSites().depositsIn(home).stream().flatMap(value->value.presentMaterials().stream()).collect(java.util.stream.Collectors.toUnmodifiableSet()));
        var navigation=NAVIGATION.getPublished(List.of(state.navigationGeometry().cells(),state.navigationGeometry().definitions()),()->
                new NavigationFacts(state.navigationGeometry().cells(),state.navigationGeometry().definitions()));
        Object custody=state.extractionSites().depositsIn(home).size()<policy.orElseThrow().maximumSitesPerSettlement()?List.of():
                SOURCE_CUSTODY.getPublished(List.of(state.replicaCustody().custodyByScope()),()->
                    state.replicaCustody().custodyByScope().values().stream().filter(lease->lease.providerId().equals(ExtractionSourceCustody.PROVIDER))
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()));
        return OPTIONS.get(state.bootstrap(),home,List.of(LandUseExclusions.columns(state),declarations,present,
                state.extractionSites().geologicalExclusions(),navigation,state.physicalDeltas(),state.siteUses(),custody),()->build(state,home));
    }
    private static List<ExtractionDeposit> build(FrontierWorldState state,SubjectId home) {
        var policy=state.bootstrap().ruleset().extraction().nativeSources().orElseThrow();
        var local=state.extractionSites().depositsIn(home);if(local.size()>=policy.maximumSitesPerSettlement() && local.stream().noneMatch(deposit->deposit.site().origin() instanceof ExtractionOrigin.Surveyed
                && deposit.site().layout().cells().size()<policy.maximumCellsPerSite()))return List.of();
        var selected=new HashSet<String>();
        for(var deposit:local)for(var material:deposit.presentMaterials())selected.add(material.id());
        var result=new ArrayList<ExtractionDeposit>();var survey=state.bootstrap().terrain().surveyedTerrain().orElseThrow();
        for(var prospect:NativeMineralProspects.read(state,home)) {
            if(selected.contains(prospect.material().id()))continue;
            directions: for(var outward:List.of(FacilityFacing.NORTH,FacilityFacing.EAST,FacilityFacing.SOUTH,FacilityFacing.WEST))
                for(int distance=1;distance<=policy.maximumInitialDepth()+2;distance++) {
                    var source=prospect.source();int x=source.x()+outward.x()*distance,z=source.z()+outward.z()*distance;
                    var height=survey.data().groundAt(x,z);if(height.isEmpty() || height.getAsInt()!=source.y()+distance-2)continue;
                    var target=new NativeMineralTarget(prospect.area(),prospect.material().id(),source,outward,SurfaceAnchor.at(x,height.getAsInt(),z));
                    var plan=NativeMiningBlueprint.compile(state,home,target);if(plan.isEmpty())continue;
                    if(local.size()>=policy.maximumSitesPerSettlement() && local.stream().noneMatch(deposit->NativeExtractionAdmission.canAppend(state,deposit,plan.orElseThrow().layout())))continue;
                    var origin=new ExtractionOrigin.Surveyed(survey.producer(),state.bootstrap().worldId(),survey.data().sha256(),target);
                    var site=new ExtractionSite(new SubjectId("option:native-mineral/"+home.value().replace(':','/')+"/"+prospect.material().id().replace(':','/')),home,plan.orElseThrow().layout(),Set.of(),origin);
                    result.add(ExtractionDeposit.initial(site,site.layout().cells().stream().filter(cell->cell.prerequisites().isEmpty())
                            .map(ExtractionLayout.Cell::id).collect(java.util.stream.Collectors.toSet())));
                    selected.add(prospect.material().id());break directions;
                }
        }
        return List.copyOf(result);
    }
    private NativeMineralOptions() { }
}
