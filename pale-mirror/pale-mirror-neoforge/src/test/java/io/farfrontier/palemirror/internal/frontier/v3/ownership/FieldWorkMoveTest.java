package io.farfrontier.palemirror.internal.frontier.v3.ownership;

import static io.farfrontier.palemirror.internal.frontier.v3.ownership.CultivationOwnerContinuationTest.*;
import static org.junit.jupiter.api.Assertions.*;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.persistence.CultivationOwnerCodec;
import java.util.*;
import org.junit.jupiter.api.Test;

class FieldWorkMoveTest {
    private static final FrontierRuleset EARLIER = FrontierRulesets.installed("frontier-v3-natural-solo-30-r14");
    private static final FrontierRuleset CHOOSING = FrontierRulesets.installed("frontier-v3-natural-solo-30-r15");
    private static final SubjectId SECOND = new SubjectId("site:second-field");

    /** The farmer stands with a hoe and empty hands in a field without open work. The second field has one cell to prepare. */
    private static CultivationOwnerState idleFarmer(Fixture f, boolean secondNeedsWork) {
        var before = f.fields();
        var key = new ResourceFieldLayout.CellId(1);
        var at = f.job().returnTo().offset(12, 0, 0);
        var layout = new ResourceFieldLayout(1, 2, List.of(new ResourceFieldLayout.Cell(key, at.support().offset(0, 1, 0), at, at)), List.of());
        var soil = ResourceFieldCycle.Soil.DIRT;
        var cycle = ResourceFieldCycle.restore(SECOND, layout, 1, Map.of(key,
                new ResourceFieldCycle.CellState(soil, ResourceFieldCycle.Crop.ABSENT, 0, false, false)));
        var fields = before.fields().declare(new ResourceSiteDeclaration(SECOND, before.owner().subject(), new SubjectId("structure:second-field"),
                ResourceSiteKind.WHEAT_FIELD, new FieldLandOrigin(FieldLandOrigin.Kind.SURVEYED, Map.of(key, soil))), cycle);
        if (!secondNeedsWork) fields = fields.replace(fields.site(SECOND), cycle.tilled(key).planted(key));
        var grants = new HashMap<>(before.grants());
        grants.put(new SiteUseState.Operation(SiteUseState.Kind.CULTIVATION, SECOND),
                Set.of(new SiteUseState.Grant(new SubjectId("land:second-field"), SiteUseState.Kind.CULTIVATION, before.owner().subject(), 1)));
        var job = f.job().transition(CultivationJob.Phase.SELECT_CELL, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), 2);
        return new CultivationOwnerState(before.owner(), before.revision(), before.landRevision(), fields, grants, Optional.empty(), 0,
                before.workSequence(), Map.of(job.actor(), job), before.surfaces(), 0, Map.of(), Map.of());
    }

    private static CultivationJob reviewed(Fixture f, CultivationOwnerState state, FrontierRuleset rules, boolean permitted, boolean shift) {
        var job = state.jobs().get(f.job().actor());
        var authority = ResidentAuthorityState.vacant(job.admission().target(), Map.of(state.owner(), Set.of(ActorActivityKind.FIELD_HARVEST)))
                .withInitialProfile(cropSupply(f).person()).opened(job.admission()).completed();
        var economy = SettlementEconomyState.fresh(new CanonicalOwnerId(state.owner().world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, state.owner().subject()),
                permitted ? new ResidentWorkPermissions(Map.of(ResidentWorkKind.AGRICULTURE, Set.of(job.actor()))) : ResidentWorkPermissions.none());
        var input = new CultivationWorkReview.Input(job.actor(), Optional.of(job), authority, f.resources().body(), economy,
                job.equipment().map(ignored -> f.resources().tool()), f.resources().stock(), Optional.empty(), Optional.of(new OwnedWorkEffect.ColdResult(f.resources().body(), f.resources().vacancy())), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, shift, true, 64, 3,
                Optional.empty(), Optional.empty(), 0, List.of(f.resources().tool()));
        return CultivationWorkReview.review(state, rules, input).orElseThrow().apply(state).jobs().get(job.actor());
    }

    @Test void aFarmerKeepsTheHoeAndGoesOnToTheNextFieldThatNeedsWork() {
        var f = fixture();
        var state = idleFarmer(f, true);
        assertEquals(CultivationJob.Phase.TO_RETURN_TOOL, reviewed(f, state, EARLIER, true, true).phase(), "earlier rules send the hoe home");
        var next = reviewed(f, state, CHOOSING, true, true);
        assertEquals(CultivationJob.Phase.SELECT_CELL, next.phase());
        assertEquals(SECOND, next.site());
        assertEquals(f.job().toolClaim(), next.toolClaim());
        assertEquals(f.job().id(), next.id());
        var moved = new CultivationOwnerState.JobChanged(next.actor(), Optional.of(state.jobs().get(next.actor())), Optional.of(next));
        var saved = CultivationOwnerCodec.snapshot(CultivationOwnerCodec.snapshot(CultivationOwnerCodec.event(CultivationOwnerCodec.event(moved)).apply(state)));
        assertEquals(next, saved.jobs().get(next.actor()), "the new field survives a restart");
    }

    @Test void theHoeStillGoesHomeWithoutOtherWorkPermissionOrShift() {
        var f = fixture();
        assertEquals(CultivationJob.Phase.TO_RETURN_TOOL, reviewed(f, idleFarmer(f, false), CHOOSING, true, true).phase());
        assertEquals(CultivationJob.Phase.TO_RETURN_TOOL, reviewed(f, idleFarmer(f, true), CHOOSING, false, true).phase());
        assertEquals(CultivationJob.Phase.TO_RETURN_TOOL, reviewed(f, idleFarmer(f, true), CHOOSING, true, false).phase());
    }

    @Test void someoneSowingByHandFinishesWithoutATool() {
        var f = fixture();
        var state = idleFarmer(f, true);
        var job = state.jobs().get(f.job().actor());
        var bare = new CultivationJob(job.admission(), job.site(), job.phase(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), job.returnTo(), Optional.empty(), 2);
        var sowing = new CultivationOwnerState(state.owner(), state.revision(), state.landRevision(), state.fields(), state.grants(), Optional.empty(), 0,
                state.workSequence(), Map.of(job.actor(), bare), state.surfaces(), 0, Map.of(), Map.of());
        assertEquals(CultivationJob.Phase.CLEARING, reviewed(f, sowing, CHOOSING, true, true).phase());
    }

    @Test void aFieldCannotBeReplacedWhileItsWorkIsInHand() {
        var f = fixture();
        var state = idleFarmer(f, true);
        var idle = state.jobs().get(f.job().actor());
        var elsewhere = new CultivationJob(idle.admission(), SECOND, CultivationJob.Phase.TO_RETURN_TOOL, idle.equipment(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), idle.returnTo(), Optional.empty(), 3);
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.JobChanged(idle.actor(), Optional.of(idle), Optional.of(elsewhere)).apply(state));
        var busy = f.job();
        var unknown = new CultivationJob(idle.admission(), new SubjectId("site:nowhere"), idle.phase(), idle.equipment(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), idle.returnTo(), Optional.empty(), 3);
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.JobChanged(idle.actor(), Optional.of(idle), Optional.of(unknown)).apply(state));
        assertThrows(IllegalArgumentException.class, () -> new CultivationOwnerState.JobChanged(busy.actor(), Optional.of(busy), Optional.of(unknown)).apply(f.fields()));
    }
}
