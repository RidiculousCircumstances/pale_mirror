package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** Disposable preparation of the existing mobile approach policy after the
 * group has stopped. Nutrition and quantities remain with their own owners. */
final class FrontierV3OwnedTransportSupplies {
    record Result(Optional<TransportRest> rest, boolean unavailable) { }
    private record Contact(Optional<SurfaceAnchor> point) { }
    private final Runnable ready;
    private TransportRest retained;
    private ActorLocation recipient, donor;
    private FrontierWorldState geometry;
    private PedestrianPreparationWaitIndex.Key key;
    private CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Contact>>> future;
    private boolean waiting;
    private final Set<SurfaceAnchor> excluded = new HashSet<>();
    private long retryAfter;
    FrontierV3OwnedTransportSupplies(Runnable ready) { this.ready = ready; }
    Optional<TransportRest> demand(TransportJob job, ResourceStockState stock, SettlementActivityState home,
            Map<SubjectId, TransportReview.Member> members, FrontierRuleset rules, long tick) {
        if (job.asset().isEmpty() || tick < retryAfter) return Optional.empty();
        var asset = job.asset().orElseThrow(); var life = rules.residentLife(); var food = life.foods().require(job.provisions().foodKind());
        if (!members.get(asset.actorId()).authority().alive()) return Optional.empty();
        for (var actor : job.provisions().members().keySet().stream().sorted().toList()) {
            var person = members.get(actor); var activity = home.people().get(actor);
            if (activity == null || activity.meal().isPresent() || !person.authority().alive() || person.authority().profile().isEmpty()) continue;
            var nutrition = activity.nutrition().accrueThrough(Math.max(tick, activity.nutrition().lastEvaluatedTick()), life,
                    person.authority().profile().orElseThrow().characteristics().effectiveMetabolismPermille(tick));
            if (!nutrition.wantsFood(life) || ActorConsumables.freePocket(stock.resources(), actor).isEmpty()
                    || ActorCarriedResources.accounts(stock.resources(), actor).stream().anyMatch(account -> life.foods().foods().keySet().stream()
                        .anyMatch(kind -> stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), kind) > 0))) continue;
            for (var account : FungibleResourceCustodySupport.accountsAtContainer(stock.resources(), asset.containerId())) {
                if (!account.claimQuantities().isEmpty()) continue;
                int available = stock.resources().unclaimedQuantity(account.id(), stock.owner().subject(), food.itemKind());
                int quantity = food.portionFor(nutrition.nutritionWanted(life), available); if (quantity == 0) continue;
                var selected = FungibleResourceCustodySupport.selectAtAccount(stock.resources(), account.id(), stock.owner().subject(), food.itemKind(), quantity).orElseThrow();
                var id = new SubjectId("custody:group-provisions/" + UUID.nameUUIDFromBytes((job.id().value() + "\n" + actor.value() + "\n" + job.transition()).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if (ActorCarriedResources.canAddAccount(stock.resources(), actor, id)) return Optional.of(new TransportRest(actor, asset.actorId(), account.id(), id, food.itemKind(), selected.lotQuantities(), Optional.empty()));
            }
        }
        return Optional.empty();
    }
    Result advance(FrontierV3ResidentEnvironment environment, TransportJob job, TransportRest rest, ResourceStockState stock,
            Map<SubjectId, TransportReview.Member> members, long tick, java.util.function.Predicate<SurfaceAnchor> compatible) {
        if (members.values().stream().anyMatch(value -> value.body().travel().isPresent())) return new Result(Optional.empty(), false);
        var receiver = members.get(rest.recipient()).body().body().location(); var carrier = members.get(rest.donor()).body().body().location();
        if (retained != null && (!retained.equals(rest) || !receiver.equals(recipient) || !carrier.equals(donor))) clear();
        if (retained == null) {
            retained = rest; recipient = receiver; donor = carrier; geometry = environment.geometry();
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, job.controller().subject()),
                    new CommandId("executor:group-provisions/" + job.id().value().replace(':', '/') + "/" + job.transition()));
        }
        // Unrelated terrain publication cannot restart this finite contact list.
        // Mode exclusions are checked against current native demand, not a revision.
        var current = environment.geometry();
        if (waiting && !FrontierV3ResidentNavigation.nativeReady(key)
                && KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, current,
                    KnownPedestrianRouteKnowledge.geometryFootprint(List.of(recipient.supportingSurface(), donor.supportingSurface()), 5)))
            return new Result(Optional.empty(), false);
        geometry = current; excluded.removeIf(compatible); waiting = false;
        if (future != null) {
            if (!future.isDone()) return new Result(Optional.empty(), false);
            var prepared = future.join(); future = null;
            if (prepared.observation().result().isEmpty()) {
                waiting = FrontierV3ResidentNavigation.awaitNative(key, prepared, ready); return new Result(Optional.empty(), false);
            }
            var point = prepared.observation().result().orElseThrow().point();
            if (point.isEmpty()) { clear(); retryAfter = tick + Math.max(1, environment.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval()); return new Result(Optional.empty(), true); }
            if (!compatible.test(point.orElseThrow())) { excluded.add(point.orElseThrow()); return new Result(Optional.empty(), false); }
            var pocket = ActorConsumables.freePocket(stock.resources(), rest.recipient());
            if (pocket.isEmpty()) { clear(); return new Result(Optional.empty(), true); }
            var order = new ActorContainerItemOrder(job.id(), rest.recipient(), ActorContainerItemOrder.Direction.TAKE,
                    new ActorContainerItemOrder.Portion.Fungible(rest.sourceAccount(), new ResourceCustody.Container(job.asset().orElseThrow().containerId()), rest.personalAccount(),
                        new ResourceCustody.Actor(rest.recipient()), Optional.empty(), rest.food(), rest.lots()),
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(job.asset().orElseThrow().containerId()), point.orElseThrow(), pocket.orElseThrow(), job.transition(), 1);
            clear(); return new Result(Optional.of(rest.contact(order)), false);
        }
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(key); var captured = geometry; var from = recipient; var source = donor; var refused = Set.copyOf(excluded);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Contact>>>prepareAssignedSlices(key.owner(), key.command(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var prepared = PedestrianRoutePlanning.<Optional<Contact>>prepare(view, reads, () -> {
                try {
                    var passages = PedestrianLocalDeparture.interiorPassages(captured, job.controller().subject(), from.supportingSurface());
                    var knowledge = KnownPedestrianRouteKnowledge.forJourney(captured, passages).forProfile(from.navigationProfile());
                    return Optional.of(new Contact(MobileContainerAccess.station(rest.recipient(), job.asset().orElseThrow().containerId(), from, source, knowledge, refused)));
                } catch (KnownPedestrianNavigation.RouteUnavailable pending) {
                    return pending.awaitable() ? Optional.empty() : Optional.of(new Contact(Optional.empty()));
                }
            });
            return PedestrianRoutePlanning.completedStep(prepared);
        }).ifPresent(value -> { future = value; value.whenComplete((ignored, failure) -> ready.run()); });
        return new Result(Optional.empty(), false);
    }
    void clear() {
        if (future != null) future.cancel(false); if (key != null) FrontierV3ResidentNavigation.releaseNative(key);
        retained = null; recipient = null; donor = null; geometry = null; key = null; future = null; waiting = false; excluded.clear();
    }
}
