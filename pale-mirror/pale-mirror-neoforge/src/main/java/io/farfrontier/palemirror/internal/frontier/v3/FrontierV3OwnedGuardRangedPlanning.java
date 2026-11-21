package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Ranged station/shot preparation over explicit independent owner inputs. The
 * shared ring search and native route-wait index retain their existing algorithms.
 */
final class FrontierV3OwnedGuardRangedPlanning {
    record Input(FrontierV3OwnedGuardPlanning.Input common, ResourceStockState stock, List<CustodyAccount> personal,
            ResourceStockChange.Borrow access, RangedStance sight, boolean stationary) {
        Input { personal = List.copyOf(personal); }
    }
    record Result(Input input, KnownPedestrianRouteKnowledge knowledge, Optional<GuardRecruitmentEvent.MissionChanged> mission,
            Optional<RangedEquipmentUse.Prepared> shot, Optional<CombatOrder> permission, String gate, FrontierV3OwnedGuardPlanning.Purpose purpose) { }
    private static final class Planning {
        final Input input;
        final PedestrianPreparationWaitIndex.Key key;
        KnownPedestrianRouteKnowledge knowledge;
        volatile FrontierWorldState geometry, latestGeometry;
        FrontierV3OwnedGuardPlanning.Reaction reaction;
        RangedPositions.Search search;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        boolean waiting;
        Planning(Input input) {
            this.input = input; var common = input.common(); var duty = common.appointment().duty();
            geometry = common.geometrySource(); latestGeometry = geometry;
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.COMBAT, duty.home()),
                    new CommandId("executor:guard-ranged/" + ActorBodyId.entityId(common.body().world(), duty.execution().actorId())
                            + "/" + duty.execution().generation() + "/" + duty.revision()));
        }
        Optional<Result> advance() {
            var latest = latestGeometry;
            if (!KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, latest)) { geometry = latest; knowledge = null; }
            var c = input.common(); var duty = c.appointment().duty(); var rules = c.geometrySource().bootstrap().ruleset();
            if (knowledge == null) {
                knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, duty.home(), List.of()).forProfile(c.body().location().navigationProfile());
                reaction = c.reaction();
            }
            if (reaction.order().isEmpty()) return Optional.of(result(Optional.empty(), Optional.empty(), "RANGED_NO_CURRENT_CONTACT",
                    reaction.mission().response().isPresent() ? FrontierV3OwnedGuardPlanning.Purpose.INVESTIGATION : FrontierV3OwnedGuardPlanning.Purpose.COVERAGE));
            if (c.combat().busy()) return Optional.of(result(Optional.empty(), Optional.empty(), "RANGED_RETAINED_OPERATION", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
            var order = reaction.order().orElseThrow(); var ranged = c.combat().mechanics().ranged();
            var service = ServiceAccessCoordinator.transientDestinations(c.geometrySource(), duty.execution().actorId());
            boolean holding = input.sight().target().equals(order.target()) && input.sight().visible() && input.sight().clearShot() && input.sight().withinRange()
                    && RangedTactics.legalStation(order, c.origin(), rules.ranged()) && !RangedTactics.relocate(ranged, order, c.tick())
                    && GuardCombatStations.available(c.home(), duty.execution(), c.origin()) && service.test(c.origin());
            if (holding && reaction.mission().response().equals(Optional.of(order.target())) && reaction.mission().station().equals(c.origin())) {
                if (!input.stationary()) return Optional.of(result(Optional.empty(), Optional.empty(), "RANGED_FINISHING_MOVEMENT", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
                if (c.combat().mechanics().recovering(duty.id(), c.tick()) || c.combat().mechanics().maneuverOpen(duty.id())
                        || c.tick() < ranged.nextAttack().getOrDefault(duty.id(), 0L))
                    return Optional.of(result(Optional.empty(), Optional.empty(), "RANGED_RECOVERY", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
                var ammunition = ActorConsumables.spendable(input.stock().resources(), input.personal(), duty.home(), GuardAmmunition.ARROW).orElse(null);
                if (ammunition == null || ammunition.authorityEpoch() != c.actuation().body().physicalEpoch()
                        || !input.access().equals(input.stock().access().get(c.combat().owner())) || input.stock().pending().containsKey(c.combat().owner()))
                    return Optional.of(result(Optional.empty(), Optional.empty(), "RANGED_WAITING_AMMUNITION", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
                var lot = ammunition.lotQuantities().keySet().stream().filter(id -> {
                    var value = input.stock().resources().lots().get(id);
                    return value != null && value.economicOwnerId().equals(duty.home()) && value.itemKind().equals(GuardAmmunition.ARROW);
                }).min(Comparator.naturalOrder()).orElseThrow();
                long attempt = Math.incrementExact(c.combat().lastAttempt());
                var shot = new RangedShot(c.actuation(), CombatMethod.CROSSBOW, duty.revision(), duty.weapon(), c.equipment().item().condition(), order.target(),
                        c.targetIncarnation(), ammunition.accountId(), lot, GuardAmmunition.ARROW, ammunition, attempt, c.tick(), order.profile(),
                        RangedTactics.choose(ranged, order, input.sight(), c.tick(), rules.ranged()), c.origin());
                var consume = new ResourceStockChange.Consume(input.stock().owner(), new OwnerOperationId(c.combat().owner(), OwnerOperationId.Kind.RESOURCE_CONSUME, attempt),
                        input.access(), c.actuation(), ammunition, Map.of(lot, 1));
                var request = new RangedEquipmentUse.Prepared(c.equipment().owner(), new OwnerOperationId(c.combat().owner(), OwnerOperationId.Kind.RANGED_EQUIPMENT_USE, attempt),
                        c.appointment().reservation(), c.equipment().revision(), c.equipment().item(), shot, consume, c.attackerIncarnation());
                return Optional.of(result(Optional.empty(), Optional.of(request), "RANGED_PREPARING_SHOT", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
            }
            if (!holding && reaction.mission().stage() == GuardMission.Stage.INTERCEPT
                    && reaction.mission().response().equals(Optional.of(order.target()))
                    && !RangedTactics.needsReplacement(ranged, order, Optional.of(input.sight()), c.tick(), rules.ranged(),
                        point -> !c.failed().contains(point) && knowledge.clearStation(point)
                            && !c.combat().mechanics().rejected(order, point, c.tick(), rules.melee())
                            && GuardCombatStations.available(c.home(), duty.execution(), point) && service.test(point)))
                return Optional.of(result(Optional.empty(), Optional.empty(), "RANGED_APPROACHING_STATION", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
            if (search == null) {
                search = new RangedPositions.Search(rules, c.combat().mechanics(), order, knowledge, c.peers(), c.tick(), c.failed(),
                        point -> GuardCombatStations.available(c.home(), duty.execution(), point) && service.test(point), holding);
            }
            search.rebase(knowledge);
            var choice = search.advance(PreparationSliceBudget.bounded(128)); if (choice.isEmpty()) return Optional.empty();
            var selected = choice.orElseThrow();
            if (selected.station().isEmpty()) {
                search = null;
                // Route requests are captured by the existing preparation context.
                return Optional.of(result(Optional.empty(), Optional.empty(), selected.reason() == MeleePosition.Reason.ROUTE_PENDING
                        ? "RANGED_WAITING_ROUTE" : "RANGED_NO_FIRING_STATION", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
            }
            var station = selected.station().orElseThrow(); var mission = reaction.mission();
            if (mission.response().equals(Optional.of(order.target())) && mission.station().equals(station)
                    && reaction.assignment().filter(value -> value.engagement().equals(reaction.envelope().orElseThrow())).isPresent())
                return Optional.of(result(Optional.empty(), Optional.empty(), "RANGED_APPROACHING_STATION", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
            var response = new SecurityState.Response(duty.id(), new SecurityState.ContactKey(duty.home(), order.target()), c.tick(), reaction.envelope().orElseThrow(),
                    reaction.assignment().filter(value -> value.contact().target().equals(order.target())).flatMap(SecurityState.Response::investigation));
            var changed = new GuardRecruitmentEvent.MissionChanged(duty.id(), duty.revision(), mission.responding(station, order.target()), Optional.of(response), c.tick());
            return Optional.of(result(Optional.of(changed), Optional.empty(), "RANGED_SELECTING_STATION", FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
        }
        private Result result(Optional<GuardRecruitmentEvent.MissionChanged> mission, Optional<RangedEquipmentUse.Prepared> shot,
                String gate, FrontierV3OwnedGuardPlanning.Purpose purpose) {
            return new Result(input, knowledge, mission, shot, reaction.order(), gate, purpose);
        }
    }
    private final Runnable ready;
    private Planning task;
    FrontierV3OwnedGuardRangedPlanning(Runnable ready) { this.ready = ready; }
    Optional<Result> advance(FrontierV3ResidentEnvironment environment, Input input) {
        if (task != null && !matches(task.input, input)) clear();
        if (task == null) task = new Planning(input);
        var selected = task; if (selected.future == null) selected.latestGeometry = input.common().geometrySource();
        if (selected.waiting && !FrontierV3ResidentNavigation.nativeReady(selected.key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(selected.geometry, selected.latestGeometry)) return Optional.empty();
        selected.waiting = false;
        if (selected.future != null) {
            if (!selected.future.isDone()) return Optional.empty();
            var step = selected.future.join(); selected.future = null;
            var result = step.observation().result();
            if (result.isEmpty() || result.orElseThrow().gate().equals("RANGED_WAITING_ROUTE")) {
                if (!step.observation().requests().isEmpty()) {
                    selected.waiting = FrontierV3ResidentNavigation.awaitNative(selected.key, step, ready); return Optional.empty();
                }
            } else { clear(); return result; }
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(selected.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(selected.key.owner(), ScheduledExecutionUrgency.COMBAT, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads, () -> {
                try { return FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(selected::advance)); }
                catch (KnownPedestrianNavigation.RouteUnavailable waiting) {
                    if (waiting.status() == PedestrianRouteResult.Status.NO_PATH)
                        return Optional.of(new Result(selected.input, selected.knowledge, Optional.empty(), Optional.empty(), Optional.empty(),
                                "RANGED_NO_FIRING_STATION:" + waiting.getMessage(), FrontierV3OwnedGuardPlanning.Purpose.COMBAT));
                    return Optional.<Result>empty();
                }
            });
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        }).ifPresent(future -> { selected.future = future; future.whenComplete((ignored, error) -> ready.run()); });
        return Optional.empty();
    }
    private static boolean matches(Input a, Input b) {
        var x = a.common(); var y = b.common();
        return x.appointment().duty().equals(y.appointment().duty()) && x.actuation().equals(y.actuation()) && x.origin().equals(y.origin())
                && x.combat().revision() == y.combat().revision() && x.equipment().revision() == y.equipment().revision()
                && x.targetIncarnation() == y.targetIncarnation() && a.stationary() == b.stationary()
                && a.sight().target().equals(b.sight().target()) && a.sight().targetPosition().equals(b.sight().targetPosition())
                && a.sight().visible() == b.sight().visible() && a.sight().clearShot() == b.sight().clearShot() && a.sight().withinRange() == b.sight().withinRange()
                && x.geometrySource().bootstrap() == y.geometrySource().bootstrap();
    }
    void clear() {
        if (task != null) { if (task.future != null) task.future.cancel(false); FrontierV3ResidentNavigation.releaseNative(task.key); task = null; }
    }
}
