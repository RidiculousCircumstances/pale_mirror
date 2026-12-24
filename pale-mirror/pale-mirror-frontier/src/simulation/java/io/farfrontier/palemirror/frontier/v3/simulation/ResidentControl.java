package io.farfrontier.palemirror.frontier.v3.simulation;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;

/** One person on an explicitly empty food ledger. The adapter can decline to
 * offer a meal. Only the normal settlement review decides what that means. */
final class ResidentControl {
    private final FrontierRuleset.ResidentLife rules;
    private final ResidentAuthorityState authority;
    private final ActorBodyOwnerState body;
    private final ResourceStockState stock;
    private final OwnerMailbox<SettlementActivityState, SettlementActivityState.Changed> activity;
    private long sequence;
    private long nextReview;

    ResidentControl(FrontierBootstrap world, ResidentProfile person) {
        var town = world.settlements().getFirst();
        var home = new CanonicalOwnerId(world.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, town.id());
        var authorityId = new CanonicalOwnerId(world.worldId(), CanonicalOwnerId.Kind.ACTOR_EXECUTION, person.id());
        authority = ResidentAuthorityState.vacant(authorityId, Map.of(home, Set.of(ActorActivityKind.MEAL)))
                .withInitialProfile(person);
        var anchor = new SurfaceAnchor(town.anchor());
        var physical = new CanonicalOwnerId(world.worldId(), CanonicalOwnerId.Kind.PHYSICAL_EXECUTION, person.id());
        var record = new ActorBodyState(physical, ActorLocation.standingOn(anchor, ActorKind.RESIDENT, UnitNavigationProfile.VILLAGER),
                FencedRecoveryState.empty());
        body = new ActorBodyOwnerState(record, Optional.empty());
        var resources = new CanonicalOwnerId(world.worldId(), CanonicalOwnerId.Kind.RESOURCE_CUSTODY, town.id());
        stock = ResourceStockState.fresh(resources, FungibleResourceLedger.empty(), Map.of(home, Set.of(ActorActivityKind.MEAL)),
                ResourceStockSources.fresh(List.of()));
        rules = world.ruleset().residentLife();
        var initial = SettlementActivityState.fresh(home, List.of(person.id()), rules);
        activity = new OwnerMailbox<>(initial, SettlementActivityState::revision, (state, change) -> change.apply(state));
        nextReview = person().nutrition().nextThresholdTick(rules, rate(0));
    }

    private int rate(long tick) {
        return authority.profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick);
    }

    private SettlementActivityState.Person person() { return activity.view().people().get(authority.owner().subject()); }
    SettlementActivityState published() { return activity.view(); }
    long due() { return nextReview; }
    ResidentNutrition read(long tick) { return person().nutrition().accrueThrough(tick, rules, rate(tick)); }

    void schedule(TurnQueue queue, long end, java.util.function.Consumer<OwnerMailbox.Receipt<SettlementActivityState.Changed>> sink) {
        long due = nextReview;
        if (due < end) queue.post(due, TurnQueue.Lane.REVIEW, authority.owner().subject().value(), () -> review(due, queue, end, sink));
    }

    private void review(long tick, TurnQueue queue, long end, java.util.function.Consumer<OwnerMailbox.Receipt<SettlementActivityState.Changed>> sink) {
        var current = activity.view();
        var input = new SettlementMealReview.Input(current.revision(), person(), authority, body, stock, Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), false, tick,
                Optional.empty(), Optional.empty());
        var ticket = new OwnerMailbox.Key(current.owner(), ++sequence);
        var result = activity.decide(ticket, current.revision(), state -> SettlementMealReview.review(state, input, rules, Set.of()));
        String owner = current.owner().subject().value();
        queue.post(tick, TurnQueue.Lane.PUBLISH, owner, () -> {
            activity.publish(result);
            queue.post(tick, TurnQueue.Lane.RECEIPT, owner, () -> {
                activity.acknowledge(result);
                if (result.event().isEmpty()) throw new IllegalStateException("owner rejected its own deadline " + result);
                nextReview = person().nutrition().nextThresholdTick(rules, rate(tick));
                queue.post(tick, TurnQueue.Lane.OBSERVE, owner, () -> sink.accept(result));
                schedule(queue, end, sink);
            });
        });
    }
}
