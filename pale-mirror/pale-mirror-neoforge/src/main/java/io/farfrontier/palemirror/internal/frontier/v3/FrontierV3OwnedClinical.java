package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import io.farfrontier.palemirror.internal.frontier.v3.trace.ActivityTrace;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;
import static io.farfrontier.palemirror.frontier.v3.model.ownership.ClinicalOwnerState.*;

/** Ready medical adapter. Domain decisions stay with its actor; native stock and body effects reuse common owners. */
final class FrontierV3OwnedClinical {
    private final FrontierBootstrap bootstrap;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private final List<Home> homes;
    private final FrontierV3ResidentBodyActivities motions;
    private final class Home {
        final Runnable ready;
        final FrontierV3SecurityOwners.ClinicalHandle owner;
        final FrontierV3SecurityOwners.ResourceHandle stock;
        final FrontierV3OwnedResourceExecutor executor;
        final FrontierV3OwnedClinicalPlanning planning;
        final Map<SubjectId, FrontierV3OwnedActivityNavigation> navigation = new HashMap<>();
        CompletableFuture<PersistentClinical.Receipt> delivery;
        PersistentClinical.Review request;
        ResourceStockColdChange pinned;
        ResourceStockChange.Borrow sliceAccess;
        CompletableFuture<Optional<List<MaterialSourceSelection.Slice>>> slices;
        ClinicalOwnerState traced;
        long nextReview;
        ServerLevel level;
        Home(FrontierV3SecurityOwners.ClinicalHandle owner) {
            this.owner = owner; ready = bindings.economicContinuation(owner.owner, FrontierV3OwnedClinical.this.ready); stock = bindings.resources().get(owner.owner.subject()); planning = new FrontierV3OwnedClinicalPlanning(ready);
            executor = new FrontierV3OwnedResourceExecutor(stock.owner, owner.owner, stock.actor, system, new FrontierV3OwnedResourceExecutor.Source() {
                public Optional<FrontierV3OwnedResourceExecutor.Access> current() {
                    return stock.read().map(read -> {
                        var pending = read.state().pending().get(owner.owner); var access = Optional.<FrontierV3OwnedResourceExecutor.NativeAccess>empty();
                        if (pending != null && pending.request() instanceof ResourceStockChange.Transfer transfer && transfer.order() instanceof ActorContainerItemOrder order) {
                            var source = stock.sources.get(order.containerEndpoint().containerId()); var person = residents.get(order.actorId());
                            if (source != null && person != null) access = person.actuationFacts().map(facts -> new FrontierV3OwnedResourceExecutor.NativeAccess(facts, source, admitted(transfer)));
                        }
                        return new FrontierV3OwnedResourceExecutor.Access(read, access);
                    });
                }
                public boolean stillAdmitted(ResourceStockChange.Prepared request) { return request.hotActuation().isPresent() && admitted(request); }
                public Optional<ActorActuationFacts> consumption(ResourceStockChange.Consume request) { return
                        Optional.ofNullable(residents.get(request.actuation().body().actorId())).flatMap(FrontierV3ResidentOwners.ResidentHandle::actuationFacts); }
                public boolean consumptionAdmitted(ResourceStockChange.Consume request, Villager actor) {
                    var session = owner.state().flatMap(ClinicalOwnerState::session).orElse(null);
                    var patient = session == null || level == null ? null : level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), session.patient()));
                    return admitted(request) && hot(request.actuation().body().actorId()).filter(request.actuation()::equals).isPresent()
                            && patient instanceof Villager nativePatient && actor.hasLineOfSight(nativePatient);
                }
                public boolean exactItem(InventoryCustody.ContainerSlot slot, ItemStack actual) {
                    return bindings.containerEquipment(slot.containerId()).stream().flatMap(value -> value.state().stream())
                            .anyMatch(value -> !value.retired() && value.item().custody().equals(slot) && FrontierV3ExactItemPresentation.exactMatch(actual, value.item()));
                }
            }, ready, Duration.ofSeconds(3));
        }
        boolean admitted(ResourceStockChange.Prepared request) {
            var state = owner.state().orElse(null); if (state == null || level == null) return false;
            var session = state.session().orElse(null);
            if (session == null || session.stock().filter(use -> use.request().equals(request)).isEmpty() || !session.participant(session.carer()).admission().successor().equals(request.access().activity().execution())) return false;
            var input = input(state, Optional.empty(), Optional.empty());
            if (input.isEmpty() || !ClinicalWorkReview.contact(session, input.orElseThrow())) return false;
            if (request instanceof ResourceStockChange.Consume) {
                var wound = state.wounds().get(session.patient()); var patient = input.orElseThrow().people().get(session.patient());
                return session.phase() == Phase.TREAT && session.work().complete() && wound != null && wound.harmRevision() == session.harmRevision()
                        && wound.observedHealth() == patient.body().body().location().condition().health().raw()
                        && (patient.vacancy().isPresent() || hot(session.patient()).isPresent() && nativeAt(session.patient(), session.station(session.patient()))
                            && level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), session.patient())) instanceof Villager nativePatient
                            && FrontierV3HealthObservation.survivor(nativePatient.getHealth()).equals(Optional.of(new FixedScalar(wound.observedHealth()))));
            }
            return session.phase() == Phase.TAKE && request instanceof ResourceStockChange.Transfer transfer && session.supply().equals(Optional.of(transfer.order()));
        }
        Optional<ActorActuationId> hot(SubjectId actor) {
            var person = residents.get(actor); var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
            if (person == null || !(entity instanceof Villager nativeBody) || person.authorityView().isEmpty() || person.bodyView().isEmpty() || person.actuationFacts().isEmpty()) return Optional.empty();
            var authority = person.authorityView().orElseThrow().state(); var body = person.bodyView().orElseThrow().state();
            var binding = body.body().recovery().current().get(ActorBodyId.recoveryBindingId(actor)); var grant = authority.current().orElse(null);
            if (binding == null || grant == null) return Optional.empty();
            var actuation = new ActorActuationId(new ActorBodyId(actor, binding.authorityEpoch()), grant.execution());
            return FrontierV3ActorActuation.current(person.actuationFacts().orElseThrow(), actuation, nativeBody) ? Optional.of(actuation) : Optional.empty();
        }
        boolean nativeAt(SubjectId actor, SurfaceAnchor station) {
            var entity = level.getEntity(ActorBodyId.entityId(bootstrap.worldId(), actor));
            return entity instanceof Villager nativeBody && FrontierV3SemanticMovement.arrived(level, nativeBody, station);
        }
        Optional<ClinicalWorkReview.Input> input(ClinicalOwnerState state, Optional<Session> offer, Optional<ResourceStockChange> action) {
            var economy = bindings.economies().get(owner.owner.subject()).state().orElse(null); if (economy == null || stock.state().isEmpty()) return Optional.empty();
            var people = new HashMap<SubjectId, ClinicalWorkReview.Person>();
            for (var actor : state.residents()) {
                var person = residents.get(actor); if (person == null || person.authorityView().isEmpty() || person.bodyView().isEmpty()) return Optional.empty();
                if (person.failed()) throw new IllegalStateException("medical resident owner stopped");
                var body = person.bodyView().orElseThrow().state(); var authority = person.authorityView().orElseThrow().state();
                var arrival = Optional.<ActorStationArrival>empty(); var participant = state.session().map(value -> value.participant(actor)).orElse(null);
                if (participant != null) {
                    var station = state.session().orElseThrow().station(actor); var hot = hot(actor);
                    if (hot.isPresent() && nativeAt(actor, station)) arrival = Optional.of(new ActorStationArrival(new ActorHotObservation(hot.orElseThrow(), body.sequence()), station));
                }
                var vacancy = body.body().location().condition().status() == ActorLifeStatus.ALIVE ? FrontierV3BodyVacancy.read(level, body) : Optional.<ActorBodyTravel.Vacancy>empty();
                people.put(actor, new ClinicalWorkReview.Person(authority, body, arrival, vacancy));
            }
            return Optional.of(new ClinicalWorkReview.Input(people, stock.state().orElseThrow(), economy, offer, action, false, Set.of(), level.getGameTime()));
        }
        void trace(ClinicalOwnerState state) {
            if (traced == state) return;
            var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
            if (scope != null) {
                var execution = state.session().map(session -> session.participant(session.carer()).admission().successor()).orElse(null);
                ActivityTrace.record(scope, execution, "clinical", ActivityTrace.Kind.STATE, state.session().map(session -> session.phase().name()).orElse("IDLE"), "", state.session().map(session ->
                        session.id().value()).orElse(owner.owner.subject().value()), level.getGameTime(), state.revision(),
                        state.session().map(session -> hot(session.carer()).isPresent() ? "HOT" : "COLD").orElse("NONE"), Map.of("wounds", state.wounds().size(), "recoveryPending", state.recovery().size(), "dressings", state.dressings()));
            }
            if (scope != null && traced != null && state.dressings() > traced.dressings()) {
                traced.session().ifPresent(session -> {
                    var request = session.stock().orElseThrow().request();
                    ActivityTrace.record(scope, session.participant(session.carer()).admission().successor(), "clinical", ActivityTrace.Kind.EVENT, "CLINICAL_DRESSED", "OWNER_APPLIED",
                            request.operation().toString(), level.getGameTime(), state.revision(), request instanceof ResourceStockColdChange ? "COLD" : "HOT",
                            Map.of("patient", session.patient().value(), "carer", session.carer().value(), "harmRevision", session.harmRevision(), "coverage", bootstrap.ruleset().clinical().coverageUnits(), "dressings", state.dressings()));
                });
            }
            traced = state;
        }
        void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
            this.level = level;
            if (owner.failed() || stock.failed()) throw new IllegalStateException("clinical/medical stock owner stopped");
            var state = owner.state().orElse(null); if (state == null || stock.read().isEmpty()) return;
            trace(state);
            if (pinned != null && (stock.state().orElseThrow().accepted(pinned) || owner.refusedStock().equals(Optional.of(pinned)))) { stock.completeCold(pinned); pinned = null; }
            if (executor.advance(level) == FrontierV3OwnedResourceExecutor.Step.CONFLICT) throw new IllegalStateException("medical native stock effect is ambiguous");
            state.session().ifPresent(session -> {
                navigation.keySet().retainAll(session.participants().keySet());
                for (var actor : session.participants().keySet()) navigation.computeIfAbsent(actor, key -> new FrontierV3OwnedActivityNavigation(residents.get(key), owner.owner, motions, ready)).advance(level, environment);
            });
            if (delivery != null) {
                if (!delivery.isDone()) return;
                if (delivery.isCompletedExceptionally()) { send(request); return; }
                var receipt = delivery.join(); owner.published(new PersistentClinical.Projection(receipt.state().revision(), receipt.state()));
                if (pinned != null && !receipt.accepted() && receipt.state().session().flatMap(Session::stock).filter(value -> value.request().equals(pinned)).isEmpty()) { stock.completeCold(pinned); pinned = null; }
                delivery = null; request = null; nextReview = receipt.accepted() ? 0 : level.getGameTime() + (state.session().isPresent() ? 5 : 20);
                if (receipt.accepted()) ready.run(); return;
            }
            if (level.getGameTime() < nextReview) return;
            var captured = input(state, Optional.empty(), Optional.empty()); if (captured.isEmpty()) return;
            var input = captured.orElseThrow(); var offer = Optional.<Session>empty();
            if (state.session().isEmpty()) {
                var facts = new HashMap<SubjectId, ActorActuationFacts>();
                for (var actor : state.residents()) residents.get(actor).actuationFacts().ifPresent(value -> facts.put(actor, value));
                offer = planning.advance(environment, new FrontierV3OwnedClinicalPlanning.Input(environment.geometry(), state, input.people(), Map.copyOf(facts), input.economy(), stock.read().orElseThrow(), stock.sources), level.getGameTime());
                var scope = FrontierV3ActivityTrace.scope(level, owner.owner.subject());
                if (ActivityTrace.enabled(scope)) ActivityTrace.record(scope, null, "clinical-selection", ActivityTrace.Kind.DECISION, planning.gate(), "", state.nextSession().value(),
                        level.getGameTime(), state.revision(), "PREPARATION", planning.observation());
            } else planning.clear();
            var action = action(environment, state, input);
            var selected = new ClinicalWorkReview.Input(input.people(), input.stock(), input.economy(), offer, action, state.session().filter(session -> session.phase() == Phase.TAKE).isPresent() && slices != null &&
                    slices.isDone() && slices.join().isEmpty(), Set.of(), level.getGameTime());
            send(new PersistentClinical.Review(state.revision(), selected, null));
        }
        void send(PersistentClinical.Review retained) {
            request = retained;
            delivery = AskPattern.<PersistentClinical.Command, PersistentClinical.Receipt>ask(owner.actor,
                    reply -> new PersistentClinical.Review(retained.revision(), retained.input(), reply), Duration.ofSeconds(3), system.scheduler()).toCompletableFuture();
            delivery.whenComplete((ignored, error) -> ready.run());
        }
        Optional<ResourceStockChange> action(FrontierV3ResidentEnvironment environment, ClinicalOwnerState state, ClinicalWorkReview.Input input) {
            var session = state.session().orElse(null);
            if (session == null || session.stock().isEmpty() || !(session.stock().orElseThrow().request() instanceof ResourceStockChange.Borrow access)
                    || !input.stock().accepted(access) || !ClinicalWorkReview.contact(session, input)) return Optional.empty();
            var person = input.people().get(session.carer()); var hot = hot(session.carer());
            var kind = session.phase() == Phase.TAKE ? OwnerOperationId.Kind.RESOURCE_TRANSFER : OwnerOperationId.Kind.RESOURCE_CONSUME;
            var operation = new OwnerOperationId(owner.owner, kind, input.stock().operationSequences().getOrDefault(new ResourceStockState.Requester(owner.owner, kind), 0L) + 1);
            if (hot.isPresent()) {
                if (session.phase() == Phase.TAKE && session.supply().isPresent()) {
                    if (!access.equals(sliceAccess)) { sliceAccess = access; slices = null; }
                    if (slices == null) {
                        var order = session.supply().orElseThrow(); var ledger = input.stock().resources();
                        environment.<Optional<List<MaterialSourceSelection.Slice>>>prepareAssignedSlices(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, owner.owner.subject()),
                            FrontierV3ResidentEnvironment.actionCommand("stock-portions", access.activity().execution()), ScheduledExecutionUrgency.ORDINARY,
                                () -> { try { return Optional.of(Optional.of(MaterialSourceSelection.select(ledger, order))); } catch (IllegalArgumentException gone) { return Optional.of(Optional.empty()); } })
                                .ifPresent(future -> { slices = future; future.whenComplete((ignored, error) -> ready.run()); });
                    } else if (slices.isDone() && slices.join().isPresent()) {
                        var order = session.supply().orElseThrow();
                        var step = new ActorItemTransferStep(new ActorHotObservation(hot.orElseThrow(), person.body().sequence()), slices.join().orElseThrow(), hot.orElseThrow().body().physicalEpoch());
                        return Optional.of(new ResourceStockChange.Transfer(stock.owner, operation, access, hot.orElseThrow(), order, step));
                    }
                } else if (session.phase() == Phase.TREAT && session.work().complete()) {
                    var binding = input.stock().resources().bindingsAtAccount(session.account()).stream().filter(value -> value.authorityEpoch() == hot.orElseThrow().body().physicalEpoch()).findFirst();
                    if (binding.isPresent()) return Optional.of(new ResourceStockChange.Consume(stock.owner, operation, access, hot.orElseThrow(), binding.orElseThrow(), session.lots()));
                }
                return Optional.empty();
            }
            if (person.vacancy().isEmpty() || person.body().travel().isPresent()) return Optional.empty();
            if (pinned != null) return Optional.of(pinned);
            var actor = new ResourceStockColdChange.Actor(person.body(), person.vacancy().orElseThrow());
            if (session.phase() == Phase.TAKE && session.supply().isPresent()) {
                var source = input.stock().sources().containers().get(session.supply().orElseThrow().containerEndpoint().containerId());
                if (source != null && source.permitsCold()) pinned = new ResourceStockColdChange.Transfer(stock.owner, operation, access, actor, session.supply().orElseThrow(), source);
            } else if (session.phase() == Phase.TREAT && session.work().complete()) {
                var account = input.stock().resources().accounts().get(session.account());
                if (account != null) pinned = new ResourceStockColdChange.Consume(stock.owner, operation, access, actor, account, session.lots());
            }
            if (pinned != null) stock.prepareCold(pinned);
            return Optional.ofNullable(pinned);
        }
    }
    FrontierV3OwnedClinical(FrontierBootstrap bootstrap, FrontierV3SecurityOwners.Bindings bindings,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.bindings = bindings; this.residents = residents; this.system = system; this.ready = ready;
        motions = new FrontierV3ResidentBodyActivities(() -> bindings);
        homes = bindings.clinicals().values().stream().sorted(Comparator.comparing(value -> value.owner.subject())).map(Home::new).toList();
    }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, int index) { homes.get(index).advance(level, environment); }
}
