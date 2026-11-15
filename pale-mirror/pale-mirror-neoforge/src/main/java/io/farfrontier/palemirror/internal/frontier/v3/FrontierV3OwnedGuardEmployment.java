package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.*;
import io.farfrontier.palemirror.frontier.v3.model.security.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import net.minecraft.server.level.ServerLevel;
import org.apache.pekko.actor.typed.ActorSystem;
import org.apache.pekko.actor.typed.javadsl.AskPattern;

/** Read-only economic preparation. Persistent economy owns publication and retained delivery;
 * resident, equipment and security owners independently validate admission. */
final class FrontierV3OwnedGuardEmployment {
    private record Person(ResidentAuthorityState authority, ActorBodyOwnerState body) { }
    private record Stock(EquipmentContainerMove.Storage storage, ExactEquipmentState state, boolean nativePresent) { }
    private record Production(ResourceStockState stock, SettlementActivityState household, int bakeries) { }
    private record Input(FrontierWorldState sources, SettlementEconomyState economy, GuardRecruitmentState security,
            List<Person> people, List<Stock> stock,Optional<CanonicalOwnerId> stockOwner, Optional<Production> production, long tick) { }
    private record Result(SettlementEconomyEvent.Reviewed decision) { }
    private static final class Preparation {
        private final Input input;
        private FrontierWorldState geometry;
        private int geometryRefusals;
        private ProtectionObligations.Calculation coverage;
        private final List<SettlementStaffingPort.Demand> demands = new ArrayList<>();
        private final List<ResidentWorkKind> kinds;
        private List<Person> candidates;
        private ResidentWorkPermissions permissions;
        private ResidentWorkSelection.PreferencePreparation preference;
        private record Choice(Stock stock, CombatMethod method) { }
        private List<Choice> choices;
        private int family, candidate, choice;
        private KnownPedestrianRouteKnowledge knowledge;
        private int target;
        Preparation(Input input) {
            this.input = input; this.geometry = input.sources();
            var adopted = new ArrayList<ResidentWorkKind>();
            if (input.sources().bootstrap().ruleset().labour().entries().containsKey(ResidentWorkKind.GUARD)) adopted.add(ResidentWorkKind.GUARD);
            if (input.production().isPresent() && input.sources().bootstrap().ruleset().labour().entries().containsKey(ResidentWorkKind.PRODUCTION)) adopted.add(ResidentWorkKind.PRODUCTION);
            kinds = List.copyOf(adopted);
        }
        Optional<Result> advance() {
            var rules = input.sources().bootstrap().ruleset(); var home = input.economy().owner().subject();
            if (coverage == null) coverage = ProtectionObligations.prepare(input.sources(), home);
            if (!coverage.advance(PreparationSliceBudget.bounded(256))) return Optional.empty();
            if (family < kinds.size()) {
                var kind = kinds.get(family++);
                if (kind == ResidentWorkKind.GUARD) {
                    var town = FrontierWorldStateSupport.settlement(input.sources().bootstrap(), home);
                    target = GuardEquipment.target(rules, SecurityCoverage.required(rules.security(), rules.resourceHarvestColdTravelTicksPerEdge(), true,
                            new SurfaceAnchor(town.anchor()), coverage.result().targets().stream().map(ProtectedTarget::observationAnchor).toList()));
                    var retained = input.security().appointments().values().stream().map(value -> value.duty().execution().actorId()).collect(java.util.stream.Collectors.toSet());
                    demands.add(new SettlementStaffingPort.Demand(kind, HumanCapability.SECURITY, target, target,
                            rules.labour().entries().get(kind).priority(), retained));
                }
                if (kind == ResidentWorkKind.PRODUCTION) {
                    var production = input.production().orElseThrow();
                    var living = input.people().stream().filter(person -> person.authority().alive() && person.body().body().location().condition().status() == ActorLifeStatus.ALIVE)
                            .map(person -> person.authority().profile().orElseThrow()).toList();
                    var food = HouseholdFoodDemand.calculate(rules, living, production.household(), production.stock(), production.bakeries(), input.tick());
                    var retained = production.household().people().entrySet().stream().filter(entry -> entry.getValue().production().isPresent()).map(Map.Entry::getKey)
                            .collect(java.util.stream.Collectors.toSet());
                    demands.add(new SettlementStaffingPort.Demand(kind, HumanCapability.INDUSTRY, food.bakers(), food.bakers(), rules.labour().entries().get(kind).priority(), retained));
                }
                return Optional.empty();
            }
            if (permissions == null) {
                var workers = input.people().stream().map(person -> new SettlementStaffingPolicy.Worker(person.authority().profile().orElseThrow(),
                        person.authority().alive() && person.body().body().location().condition().status() == ActorLifeStatus.ALIVE,
                        true, input.security().appointments().values().stream().noneMatch(value -> value.duty().execution().actorId().equals(person.authority().owner().subject()))
                            && person.authority().current().isEmpty() && person.authority().pending().isEmpty() && person.authority().continuations().isEmpty()
                            && input.production().flatMap(value -> Optional.ofNullable(value.household().people().get(person.authority().owner().subject()))).flatMap(SettlementActivityState.Person::production).isEmpty(), false)).toList();
                permissions = SettlementStaffingPolicy.allocate(home, input.economy().permissions(), workers, demands);
                candidates = input.people().stream().filter(person -> permissions.permits(ResidentWorkKind.GUARD, person.authority().owner().subject())
                        && person.authority().alive() && person.authority().current().isEmpty() && person.authority().pending().isEmpty()
                        && person.authority().continuations().isEmpty() && person.body().body().location().condition().status() == ActorLifeStatus.ALIVE)
                        .sorted(Comparator.comparingInt((Person person) -> permissions.priority(ResidentWorkKind.GUARD, person.authority().owner().subject()))
                            .thenComparing(Comparator.comparingInt((Person person) -> person.authority().profile().orElseThrow().capability(HumanCapability.SECURITY)).reversed())
                            .thenComparing(person -> person.authority().owner().subject())).toList();
                return Optional.empty();
            }
            if (input.security().pending().isPresent() || input.security().appointments().size() >= target || candidate >= candidates.size()) return completed(Optional.empty());
            var person = candidates.get(candidate);
            if (preference == null) preference = ResidentWorkComposition.SELECTION.preparePreference(input.sources(), person.authority().profile().orElseThrow(),
                    ResidentWorkKind.GUARD, input.tick(), permissions);
            if (!preference.advance(PreparationSliceBudget.bounded(8))) return Optional.empty();
            var preferred = preference.result();
            if (preferred.isEmpty() || !preferred.orElseThrow().preferred()) { preference = null; candidate++; return Optional.empty(); }
            if (choices == null) {
                int ranged = input.security().policy().rangedTarget(target);
                long currentRanged = input.security().appointments().values().stream().filter(value -> value.duty().method() == CombatMethod.CROSSBOW).count();
                var options = new ArrayList<Choice>();
                for (var method : List.of(CombatMethod.MELEE, CombatMethod.CROSSBOW)) {
                    if(method==CombatMethod.CROSSBOW && input.stockOwner().isEmpty())continue;
                    long current = method == CombatMethod.CROSSBOW ? currentRanged : input.security().appointments().size() - currentRanged;
                    int desired = method == CombatMethod.CROSSBOW ? ranged : target - ranged;
                    if (current >= desired) continue;
                    for (var stock : input.stock()) {
                        var item = stock.state();
                        if (item.retired() || item.groundLoss().active() || item.containerMove().pending().isPresent()
                                || !stock.nativePresent() || item.reservation().isPresent() || item.transfer().isPresent() || item.combatPending() || item.death().pending().isPresent()
                                || input.security().appointments().values().stream().anyMatch(value -> value.duty().weapon().equals(item.item().id()))
                                || !GuardEquipment.requirements(method).serviceable(rules.tools(), item.item())) continue;
                        options.add(new Choice(stock, method));
                    }
                }
                choices = List.copyOf(options);
            }
            if (choice >= choices.size()) { choices = null; knowledge = null; choice = 0; preference = null; candidate++; return Optional.empty(); }
            if (knowledge == null) knowledge = KnownPedestrianRouteKnowledge.forPublicJourney(geometry, home, List.of()).forProfile(person.body().body().location().navigationProfile());
            var selected = choices.get(choice); var stock = selected.stock(); var item = stock.state();
            var endpoint = stock.storage().container().storage().orElseThrow().endpoint();
            try { knowledge.plannedBetween(person.body().body().location().supportingSurface(), endpoint.station()); }
            catch (KnownPedestrianNavigation.RouteUnavailable unavailable) {
                if (unavailable.status() == PedestrianRouteResult.Status.NO_PATH) { choice++; geometryRefusals++; }
                // An unresolved query remains at this exact candidate. The native
                // wait index acquires its existing route demand and wakes this cursor.
                return Optional.empty();
            }
            var actor = person.authority().owner().subject();
            var offer = new GuardRecruitmentOffer(input.security().owner(), new OwnerOperationId(input.economy().owner(), OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER,
                    Math.incrementExact(input.economy().offerSequence())), new SubjectId("guard-duty:" + actor.value().replace(':', '-')),
                    person.authority().owner(), person.authority().generation(), item.owner(), item.item(), item.revision(), endpoint, selected.method(), target,
                    selected.method()==CombatMethod.CROSSBOW?input.stockOwner():Optional.empty());
            return completed(Optional.of(offer));
        }
        /** Only a completed worker portion may refresh its geometric read view.
         * CPU yields retain every cursor; changed negative geometry invalidates
         * only geometric refusals, never substitutes a different economic offer.
         */
        boolean refreshGeometry(FrontierWorldState current) {
            if (KnownPedestrianRouteKnowledge.sameGeometryInputs(geometry, current)) return false;
            geometry = current; knowledge = null;
            if (geometryRefusals > 0) { candidate = 0; choice = 0; choices = null; preference = null; geometryRefusals = 0; }
            return true;
        }
        private Optional<Result> completed(Optional<GuardRecruitmentOffer> offer) {
            return Optional.of(new Result(new SettlementEconomyEvent.Reviewed(input.economy().revision(), permissions, target, offer)));
        }
    }
    private final FrontierBootstrap bootstrap;
    private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
    private final FrontierV3SecurityOwners.Bindings bindings;
    private final ActorSystem<?> system;
    private final Runnable ready;
    private static final class Planning {
        final Preparation preparation;
        final PedestrianPreparationWaitIndex.Key key;
        CompletableFuture<PedestrianRoutePlanning.Prepared<Optional<Result>>> future;
        boolean waiting;
        Planning(Input input) {
            preparation = new Preparation(input);
            key = new PedestrianPreparationWaitIndex.Key(new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, input.economy().owner().subject()),
                    new CommandId("executor:economic-employment-" + input.economy().owner().subject().value().replace(':', '-') + "-" + input.economy().revision()));
        }
    }
    private final Map<SubjectId, Planning> plans = new LinkedHashMap<>();
    private record Delivery(SettlementEconomyEvent.Reviewed decision, CompletableFuture<PersistentSettlementEconomy.Receipt> receipt) { }
    private final Map<SubjectId, Delivery> deliveries = new LinkedHashMap<>();
    private final Map<SubjectId, List<Boolean>> stockReadiness = new LinkedHashMap<>();
    private final Map<SubjectId, Long> nextReview = new LinkedHashMap<>();
    private String gate = "RECOVERING";
    private int cursor;
    FrontierV3OwnedGuardEmployment(FrontierBootstrap bootstrap, Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents,
            FrontierV3SecurityOwners.Bindings bindings, ActorSystem<?> system, Runnable ready) {
        this.bootstrap = bootstrap; this.residents = residents; this.bindings = bindings; this.system = system; this.ready = ready;
    }
    String diagnostic() { return gate; }
    void advance(ServerLevel level, FrontierV3ResidentEnvironment environment) {
        var homes = bootstrap.settlements(); var budget = new FrontierV3PhysicalTransitionBudget(500_000L, System::nanoTime);
        for (int count = 0; count < Math.min(4, homes.size()) && budget.tryStart(); count++) {
            cursor = Math.floorMod(cursor, homes.size()); var home = homes.get(cursor++); advance(level, environment, home);
        }
    }
    private void advance(ServerLevel level, FrontierV3ResidentEnvironment environment, Settlement home) {
        var economy = bindings.economies().get(home.id()); var security = bindings.homes().get(home.id());
        if (economy == null || security == null || economy.state().isEmpty() || security.view().isEmpty()) return;
        if (economy.failed() || security.failed()) throw new IllegalStateException("economic employment owner stopped");
        var state = economy.state().orElseThrow();
        var delivery = deliveries.get(home.id());
        if (delivery != null) {
            if (!delivery.receipt().isDone()) return;
            if (delivery.receipt().isCompletedExceptionally()) {
                if (state.revision() == delivery.decision().expectedRevision()) send(home.id(), economy, delivery.decision());
                else deliveries.remove(home.id());
                gate = "RECONCILING_ECONOMIC_DELIVERY"; return;
            }
            var receipt = delivery.receipt().join(); economy.published(new PersistentSettlementEconomy.Projection(receipt.state().revision(), receipt.state())); deliveries.remove(home.id());
            nextReview.put(home.id(), level.getGameTime() + bootstrap.ruleset().cadence().strategicReviewInterval()); return;
        }
        if (state.pending().isPresent()) { gate = "WAITING_RETAINED_EMPLOYMENT"; return; }
        var plan = plans.get(home.id());
        if (plan != null) {
            // UNKNOWN_GEOMETRY is a wait for a newer geometric read view. A
            // completed query against the old immutable view cannot wake itself.
            if (plan.future != null && !plan.future.isDone()) return;
            if (plan.preparation.refreshGeometry(environment.geometry())) {
                if (plan.future != null) { plan.future.join(); plan.future = null; }
                FrontierV3ResidentNavigation.releaseNative(plan.key); plan.waiting = false;
            }
            if (plan.waiting) {
                if (!FrontierV3ResidentNavigation.nativeReady(plan.key)) return;
                plan.waiting = false;
            }
            if (plan.future != null) {
                if (!plan.future.isDone()) return;
                var step = plan.future.join(); plan.future = null;
                if (step.observation().result().isPresent()) {
                    var result = step.observation().result().orElseThrow(); plans.remove(home.id()); FrontierV3ResidentNavigation.releaseNative(plan.key);
                    if (result.decision().expectedRevision() != state.revision()) return;
                    send(home.id(), economy, result.decision()); gate = "PUBLISHING_ECONOMIC_CHOICE"; return;
                }
                plan.waiting = true; FrontierV3ResidentNavigation.awaitNative(plan.key, step, ready); gate = "WAITING_EQUIPMENT_ROUTE"; return;
            }
            prepare(environment, plan); return;
        }
        if (!bootstrap.ruleset().labour().entries().containsKey(ResidentWorkKind.GUARD)) return;
        var people = new ArrayList<Person>();
        for (var declaration : home.residents()) {
            var person = residents.get(declaration.id()); if (person == null || person.failed() || person.authorityView().isEmpty() || person.bodyView().isEmpty()) return;
            people.add(new Person(person.authorityView().orElseThrow().state(), person.bodyView().orElseThrow().state()));
        }
        var stock = new ArrayList<Stock>();
        for (var item : bindings.equipment().values()) if (item.seed.item().economicOwnerId().equals(home.id())) {
            if(item.failed() || item.state().isEmpty())return;var current=item.state().orElseThrow();
            if(current.retired())continue;var source=item.warehouse().orElse(null);if(source==null)continue;var position=source.surface().position();
            if(current.retired())continue;
            var block = new net.minecraft.core.BlockPos(position.x(), position.y(), position.z());
            var container = FrontierV3FixedContainerProviders.inspect(level, block, source.container()).filter(FrontierV3PhysicalContainer::declared).orElse(null);
            if (!(current.item().custody() instanceof InventoryCustody.ContainerSlot slot)) continue;
            boolean present = container != null && slot.slot() < container.inventory().getContainerSize()
                    && FrontierV3ExactItemPresentation.exactMatch(container.inventory().getItem(slot.slot()), current.item());
            stock.add(new Stock(source,current,present));
        }
        stock.sort(Comparator.comparing(value -> value.state().item().id()));
        var readiness = stock.stream().map(value -> value.nativePresent() && value.state().reservation().isEmpty()).toList();
        var priorReadiness = stockReadiness.put(home.id(), readiness);
        if (readiness.equals(priorReadiness) && level.getGameTime() < nextReview.getOrDefault(home.id(), 0L)) return;
        var resource=bindings.resources().get(home.id());
        var household = bindings.activities().get(home.id());
        var production = Optional.<Production>empty();
        if (resource != null && resource.state().isPresent() && household != null && household.state().isPresent() && bootstrap.ruleset().goodsTrade().supplyPlanning().reserves().isPresent()) {
            int bakeries = Math.toIntExact(resource.sources.values().stream().filter(value -> value.container().productionStation()
                    .filter(spec -> spec.capability() == ProductionStationSpec.Capability.BAKING).isPresent()).count());
            if (bakeries > 0) production = Optional.of(new Production(resource.state().orElseThrow(), household.state().orElseThrow(), bakeries));
        }
        var input = new Input(environment.geometry(), state, security.view().orElseThrow().state(), List.copyOf(people), List.copyOf(stock),
                resource==null?Optional.empty():Optional.of(resource.owner), production, level.getGameTime());
        var task = new Planning(input); plans.put(home.id(), task); prepare(environment, task);
        gate = "ECONOMIC_PREPARATION";
    }
    private void prepare(FrontierV3ResidentEnvironment environment, Planning task) {
        var view = PedestrianRoutePlanning.readView(); var reads = FrontierV3ResidentNavigation.nativeReads(task.key);
        environment.<PedestrianRoutePlanning.Prepared<Optional<Result>>>prepareOwnerSlices(task.key.owner(), ScheduledExecutionUrgency.ORDINARY, () -> {
            var step = PedestrianRoutePlanning.prepare(view, reads,
                    () -> FrontierWorldState.duringUnpublishedTransition(() -> ImmutablePlanningScope.within(task.preparation::advance)));
            return step.observation().result().isPresent() || !step.observation().requests().isEmpty() ? Optional.of(step) : Optional.empty();
        }).ifPresent(future -> { task.future = future; future.whenComplete((ignored, failure) -> ready.run()); });
    }
    private void send(SubjectId home, FrontierV3SecurityOwners.EconomyHandle economy, SettlementEconomyEvent.Reviewed decision) {
        var future = org.apache.pekko.pattern.Patterns.retry(() -> AskPattern.<PersistentSettlementEconomy.Command, PersistentSettlementEconomy.Receipt>ask(economy.actor,
                reply -> new PersistentSettlementEconomy.Review(decision, reply), Duration.ofSeconds(3), system.scheduler()), 2, Duration.ofMillis(50), system).toCompletableFuture();
        deliveries.put(home, new Delivery(decision, future)); future.whenComplete((ignored, failure) -> ready.run());
    }

}
