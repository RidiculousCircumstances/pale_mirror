package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.ActorSystem;

/** Field delivery selects an actual receiving port; all inventory mutation is
 * delegated to the same resource executor used by other personal transfers. */
final class FrontierV3OwnedFieldCargo {
    private static final class Plan {
        final FrontierWorldState geometry;
        final CultivationJob job;
        final CustodyAccount cargo;
        final String kind;
        final boolean cold;
        final ActorActuationFacts facts;
        final ResidentProfile profile;
        final List<ResourceStockGenesis.Source> stores;
        KnownPedestrianRouteKnowledge knowledge;
        List<SurfaceAnchor> contacts;
        int store, contact;
        Plan(FrontierWorldState geometry, CultivationJob job, CustodyAccount cargo, String kind, ActorActuationFacts facts, ResidentProfile profile, List<ResourceStockGenesis.Source> stores, boolean cold) {
            this.cold = cold; this.geometry = geometry; this.job = job; this.cargo = cargo; this.kind = kind; this.facts = facts; this.profile = profile; this.stores = stores;
        }
        Optional<Optional<ActorContainerItemOrder>> advance() {
            if (knowledge == null) {
                var passages = new ArrayList<>(PedestrianLocalDeparture.interiorPassages(geometry, job.admission().operation().producer().subject(), facts.location().supportingSurface()));
                stores.forEach(value -> passages.addAll(ShipmentEndpointComposition.passages(geometry, value.container().storage().orElseThrow().endpoint())));
                knowledge = PedestrianLocalDeparture.forOwnedResident(geometry, profile, facts, passages); return Optional.empty();
            }
            if (store >= stores.size()) return Optional.of(Optional.empty());
            var selected = stores.get(store); if (contacts == null) contacts = StorageInteractionStations.potential(selected.surface().position());
            if (contact >= contacts.size()) { store++; contact = 0; contacts = null; return Optional.empty(); }
            var point = contacts.get(contact);
            if (!knowledge.surfacesAt(point.x(), point.z()).contains(point) || knowledge.geometry().blocked(point)) { contact++; return Optional.empty(); }
            try { knowledge.plannedBetween(facts.location().supportingSurface(), point); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) { if (unavailable.status() == PedestrianRouteResult.Status.NO_PATH) contact++; return Optional.empty(); }
            var destination = new ResourceCustody.Container(selected.container().id());
            return Optional.of(Optional.of(new ActorContainerItemOrder(job.id(), job.actor(), ActorContainerItemOrder.Direction.PLACE,
                    new ActorContainerItemOrder.Portion.Fungible(cargo.id(), cargo.custody(), ContainerResourceAccounts.id(destination), destination, Optional.empty(), kind, cargo.lotQuantities()),
                    new ActorContainerItemOrder.ContainerEndpoint.FungibleContainer(selected.container().id()), point, cargo.actorPresentation().orElseThrow(),
                    job.admission().operation().sequence(), 1)));
        }
    }
    private final FrontierV3SecurityOwners.CultivationHandle owner;
    private final FrontierV3SecurityOwners.ResourceHandle resource;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final FrontierV3OwnedResourceExecutor executor;
    private final Runnable ready;
    private static final class Choice {
        Plan plan;
        CompletableFuture<Optional<ActorContainerItemOrder>> preparing;
        Optional<ActorContainerItemOrder> selected = Optional.empty();
        long nextPlan;
    }
    private final Map<SubjectId, Choice> choices = new HashMap<>();
    private final Map<SubjectId, Long> unavailable = new HashMap<>();
    FrontierV3OwnedFieldCargo(FrontierV3SecurityOwners.CultivationHandle owner, FrontierV3SecurityOwners.ResourceHandle resource,
            FrontierV3SecurityOwners.Bindings bindings, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.owner = owner; this.resource = resource; this.residents = residents; this.ready = ready;
        executor = new FrontierV3OwnedResourceExecutor(resource.owner, owner.owner, resource.actor, system, new FrontierV3OwnedResourceExecutor.Source() {
            public Optional<FrontierV3OwnedResourceExecutor.Access> current() {
                return resource.read().map(read -> {
                    var pending = read.state().pending().get(owner.owner); var access = Optional.<FrontierV3OwnedResourceExecutor.NativeAccess>empty();
                    if (pending != null && pending.request() instanceof ResourceStockChange.Transfer request && request.order() instanceof ActorContainerItemOrder order) {
                        var source = resource.sources.get(order.containerEndpoint().containerId()); var person = residents.get(order.actorId());
                        if (source != null && person != null) access = person.actuationFacts().map(facts -> new FrontierV3OwnedResourceExecutor.NativeAccess(facts, source, admitted(request)));
                    }
                    return new FrontierV3OwnedResourceExecutor.Access(read, access);
                });
            }
            public boolean stillAdmitted(ResourceStockChange.Prepared request) {
                var person = residents.get(request.actuation().body().actorId());
                return person == null || person.authorityView().isEmpty() || person.authorityView().orElseThrow().state().permitsActuation(request.actuation().execution()) && admitted(request);
            }
            public boolean exactItem(InventoryCustody.ContainerSlot slot, ItemStack actual) {
                return bindings.containerEquipment(slot.containerId()).stream().flatMap(value -> value.state().stream())
                        .anyMatch(value -> !value.retired() && value.item().custody().equals(slot) && FrontierV3ExactItemPresentation.exactMatch(actual, value.item()));
            }
        }, ready, Duration.ofSeconds(3));
    }
    private boolean admitted(ResourceStockChange.Prepared request) {
        return owner.state().flatMap(state -> Optional.ofNullable(state.jobs().get(request.actuation().body().actorId())))
                .filter(job -> job.phase() == CultivationJob.Phase.DEPOSIT && job.admission().successor().equals(request.actuation().execution())
                    && job.stock().filter(use -> use.request().equals(request)).isPresent()).isPresent();
    }
    void advance(ServerLevel level) {
        owner.state().ifPresent(state -> choices.keySet().retainAll(state.jobs().keySet()));
        if (executor.advance(level) == FrontierV3OwnedResourceExecutor.Step.CONFLICT) throw new IllegalStateException("field cargo transfer has an ambiguous native result");
    }
    Optional<ActorContainerItemOrder> destination(ServerLevel level, FrontierV3ResidentEnvironment environment, CultivationJob job, boolean cold) {
        var choice = choices.computeIfAbsent(job.actor(), ignored -> new Choice());
        var stock = resource.state().orElseThrow(); var cargo = stock.resources().accounts().get(job.cargoAccount());
        if (cargo == null || cargo.lotQuantities().isEmpty()) return Optional.empty();
        var person = residents.get(job.actor()); if (person == null || person.actuationFacts().isEmpty() || person.authorityView().isEmpty()) return Optional.empty();
        if (choice.plan != null && (choice.plan.cold != cold || !choice.plan.job.id().equals(job.id()) || !choice.plan.cargo.equals(cargo)
                || !KnownPedestrianRouteKnowledge.sameGeometryInputs(choice.plan.geometry, environment.geometry()))) {
            if (choice.preparing != null) choice.preparing.cancel(false); choice.preparing = null; choice.plan = null; choice.selected = Optional.empty();
        }
        if (choice.preparing != null && choice.preparing.isDone()) { choice.selected = choice.preparing.join(); choice.preparing = null; }
        if (choice.selected.isPresent()) {
            var source = stock.sources().containers().get(choice.selected.orElseThrow().containerEndpoint().containerId());
            if (source != null && (cold ? source.permitsCold() : source.phase() == ResourceStockSource.Phase.HOT)) return choice.selected;
            choice.selected = Optional.empty(); choice.plan = null;
        }
        if (choice.preparing != null || level.getGameTime() < choice.nextPlan) return Optional.empty();
        var kind = stock.resources().lots().get(cargo.lotQuantities().keySet().iterator().next()).itemKind();
        var stores = resource.sources.values().stream().filter(value -> ResourceStorageSelection.permits(value.container(), owner.owner.subject(), kind,
                Set.of(ResourceStorageRole.WAREHOUSE, ResourceStorageRole.LOCAL_BUFFER))
                        && (cold ? Optional.ofNullable(stock.sources().containers().get(value.container().id())).filter(ResourceStockSource::permitsCold).isPresent() : stock.sources().hot(value.container().id()))
                    && unavailable.getOrDefault(value.container().id(), 0L) <= level.getGameTime()).sorted(Comparator.comparing(value -> value.container().id())).toList();
        choice.plan = new Plan(environment.geometry(), job, cargo, kind, person.actuationFacts().orElseThrow(), person.authorityView().orElseThrow().state().profile().orElseThrow(), stores, cold);
        var retained = choice.plan;
        environment.<Optional<ActorContainerItemOrder>>prepareOwnerSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()), ScheduledExecutionUrgency.ORDINARY,
                retained::advance).ifPresent(value -> { choice.preparing = value; value.whenComplete((ignored, failure) -> ready.run()); });
        choice.nextPlan = level.getGameTime() + Math.max(1, environment.geometry().bootstrap().ruleset().cadence().resourceHarvestRetryInterval());
        return Optional.empty();
    }
    private void clear(SubjectId actor) {
        var choice = choices.get(actor); if (choice == null) return;
        if (choice.preparing != null) choice.preparing.cancel(false);
        choice.preparing = null; choice.plan = null; choice.selected = Optional.empty();
    }
    void rejected(ActorContainerItemOrder order, long tick, FrontierRuleset rules) {
        unavailable.put(order.containerEndpoint().containerId(), tick + Math.max(1, rules.cadence().resourceHarvestRetryInterval())); clear(order.actorId());
    }
    Optional<ActorItemTransferStep> step(ServerLevel level, CultivationJob job, ActorActuationId hot, long bodySequence) {
        var order = job.delivery().orElseThrow(); var source = resource.sources.get(order.containerEndpoint().containerId());
        if (source == null) return Optional.empty();
        List<MaterialSourceSelection.Slice> slices;
        try { slices = MaterialSourceSelection.select(resource.state().orElseThrow().resources(), order); }
        catch (IllegalArgumentException changed) { return Optional.empty(); }
        var result = FrontierV3OwnedMaterialPlacement.step(level, order, hot, bodySequence, slices, resource.read().orElseThrow(), source);
        if (result.isEmpty()) {
            unavailable.put(source.container().id(), level.getGameTime() + 40);
            clear(job.actor());
        }
        return result;
    }
}
