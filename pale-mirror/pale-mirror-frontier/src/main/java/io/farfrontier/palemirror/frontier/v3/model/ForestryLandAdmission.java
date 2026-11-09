package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;

/** Prospective right at source selection; continuations retain the admitted nominal grant. */
public final class ForestryLandAdmission {
    public static boolean available(FrontierWorldState state, SubjectId home, GrayboxForestPlan.Header header) {
        var rights=state.siteUses();
        if(state.bootstrap().ruleset().forestry().source()!=ForestryRules.Source.NATIVE_TREES)
            return rights.permits(header.operation(),home,header.origin());
        var area=rights.areas().get(header.operation().id());
        if(area==null || !rights.available(area.id(),SiteUseState.Kind.FORESTRY,home) || !area.extent().contains(header.origin()))
            return false;
        var tree=ForestKnowledge.require(state,header.tree()).declaration();
        // A border tree cannot spend a neighbouring parcel's right. No partial entitlement is invented.
        for(int log=0;log<tree.logs().size();log++)
            if(!area.extent().contains(tree.logs().position(tree.origin(),log))) return false;
        return true;
    }
    public static Optional<SiteUseState> prospective(FrontierWorldState state, SubjectId home, GrayboxForestPlan.Header header) {
        if(!available(state,home,header)) return Optional.empty();
        var rights=state.siteUses();
        return Optional.of(rights.permits(header.operation(),home,header.origin()) ? rights
                : rights.admit(header.operation(),header.operation().id(),home));
    }
    public static SiteUseState.Grant grant(SiteUseState rights, SubjectId home, GrayboxForestPlan.Header header) {
        return rights.operations().getOrDefault(header.operation(),Set.of()).stream()
                .filter(use->use.holder().equals(home) && rights.areas().get(use.area()).extent().contains(header.origin()))
                .findFirst().orElseThrow(()->new IllegalArgumentException("forest selection lacks its exact admitted right"));
    }
    public static SiteUseState require(FrontierWorldState state, SubjectId home, ForestryWork.Target target) {
        var header=ForestKnowledge.knownBy(state,home).stream().filter(value->value.tree().equals(target.tree())
                && value.operation().equals(target.operation())).findFirst().orElseThrow(
                        ()->new IllegalArgumentException("forest selection lost its declared source operation"));
        var rights=prospective(state,home,header).orElseThrow(()->new IllegalArgumentException("forest source land is unavailable"));
        if(!target.use().equals(grant(rights,home,header))) throw new IllegalArgumentException("stale or foreign forest grant generation");
        return rights;
    }
    private ForestryLandAdmission() { }
}
