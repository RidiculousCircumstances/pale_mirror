package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.kernel.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Discretionary admission on the declared home owner. Selection is private;
 * publication reads the same local inputs and establishes new domain clocks. */
final class PopulationBirthReviewAdvice {
    private static final Set<ResourceStorageRole> ROLES = Set.of(ResourceStorageRole.WAREHOUSE);
    private static final ImmutableGroupView<SubjectId, ResidentProfile, SubjectId> RESIDENTS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, Household, SubjectId> HOUSEHOLDS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, ResidentBirthJob, SubjectId> JOBS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, ContainerRecord, SubjectId> STORES = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, ExactItemStack, SubjectId> ITEMS = new ImmutableGroupView<>();
    private static final ImmutableGroupView<SubjectId, CustodyAccount, SubjectId> ACCOUNTS = new ImmutableGroupView<>();
    private PopulationBirthReviewAdvice() { }

    private record Resident(SubjectId household, boolean alive, boolean hungry) { }
    private record Account(CustodyAccount custody, Map<SubjectId, ResourceLot> lots,
            Map<SubjectId, ClaimAllocation> claims, Set<PhysicalStackBinding> bindings) { }
    private record Store(ResourceStoragePolicy policy, boolean blocked, boolean live, boolean pending,
            Map<SubjectId, ExactItemStack> items, Set<SubjectId> unconfirmed, Map<SubjectId, Account> accounts) { }
    private record Inputs(FrontierBootstrap bootstrap, boolean activeJob, int housing,
            Map<SubjectId, Resident> residents, Map<SubjectId, Household> households, int reserve,
            Map<SubjectId, Store> stores, ResidentProfile outputResident, ActorLocation outputActor) {
        static Inputs capture(FrontierWorldState state, SubjectId home, int ordinal, long tick) {
            var residents = new HashMap<SubjectId, Resident>();
            for (var resident : RESIDENTS.unorderedRows(state.bootstrap(), state.humanPopulation().residents(), row -> Set.of(row.settlementId()), home)) {
                boolean alive = state.actorLocations().get(resident.id()).condition().status() == ActorLifeStatus.ALIVE;
                residents.put(resident.id(), new Resident(resident.householdId(), alive,
                        alive && state.humanPopulation().nutrition(resident.id()).wantsFood(state.bootstrap().ruleset().residentLife())));
            }
            var households = new HashMap<SubjectId, Household>();
            HOUSEHOLDS.unorderedRows(state.bootstrap(), state.humanPopulation().households(), row -> Set.of(row.settlementId()), home)
                    .forEach(row -> households.put(row.id(), row));
            boolean active = !JOBS.unorderedRows(state.bootstrap(), state.humanPopulation().birthJobs(), row -> Set.of(row.settlementId()), home).isEmpty();
            int housing = SettlementFacilityCapability.housingCapacity(state, home);
            boolean mayConsider = !active && !households.isEmpty() && residents.values().stream().filter(Resident::alive).count() < housing
                    && residents.values().stream().noneMatch(Resident::hungry);
            var stores = new HashMap<SubjectId, Store>();
            if (mayConsider) for (var container : STORES.unorderedRows(state.bootstrap(), state.inventory().containers(), row -> Set.of(row.ownerId()), home)) {
                var policy = container.storage().orElse(null);
                if (policy == null || !ROLES.contains(policy.role()) || !policy.filter().accepts(PopulationBirthProcess.BREAD)) continue;
                var items = new HashMap<SubjectId, ExactItemStack>(); var unconfirmed = new HashSet<SubjectId>();
                for (var item : ITEMS.unorderedRows(state.bootstrap(), state.inventory().items(), row -> row.custody() instanceof InventoryCustody.ContainerSlot slot
                        ? Set.of(slot.containerId()) : Set.of(), container.id())) {
                    if (!item.economicOwnerId().equals(home) || !item.itemKind().equals(PopulationBirthProcess.BREAD)) continue;
                    items.put(item.id(), item);
                    if (SettlementFoodPolicy.hasUnconfirmedPhysicalCustody(state, item.id())) unconfirmed.add(item.id());
                }
                var resources = state.inventory().fungibleResources(); var accounts = new HashMap<SubjectId, Account>();
                for (var account : ACCOUNTS.unorderedRows(state.bootstrap(), resources.accounts(), row -> row.custody() instanceof ResourceCustody.Container held
                        ? Set.of(held.containerId()) : Set.of(), container.id())) {
                    var lots = new HashMap<SubjectId, ResourceLot>(); var claims = new HashMap<SubjectId, ClaimAllocation>();
                    account.lotQuantities().keySet().forEach(id -> lots.put(id, Objects.requireNonNull(resources.lots().get(id))));
                    account.claimQuantities().keySet().forEach(id -> claims.put(id, Objects.requireNonNull(resources.claims().get(id))));
                    accounts.put(account.id(), new Account(account, Map.copyOf(lots), Map.copyOf(claims), Set.copyOf(resources.bindingsAtAccount(account.id()))));
                }
                stores.put(container.id(), new Store(policy, ReferenceContainerCustody.blocksCanonicalUse(state, container.id()),
                        ReferenceContainerCustody.hasLiveCustody(state, container.id()), ContainerPhysicalAuthorityComposition.pending(state, container.id()),
                        Map.copyOf(items), Set.copyOf(unconfirmed), Map.copyOf(accounts)));
            }
            var output = PopulationBirthProcess.residentId(home, ordinal);
            return new Inputs(state.bootstrap(), active, housing, Map.copyOf(residents), Map.copyOf(households),
                    mayConsider ? SettlementFoodPolicy.reserveRequirement(state, home, tick) : 0, Map.copyOf(stores),
                    state.humanPopulation().resident(output), state.actorLocations().get(output));
        }
    }
    static FrontierScheduledPlanner planner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return PopulationBirthProcess.planReview(state, action);
            }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                return PopulationBirthProcess.planReview(state, action, at.ticks());
            }
            @Override public Optional<ScheduledAdvisory<FrontierWorldState>> advice(FrontierWorldState state, ScheduledAction action, SimInstant at) {
                int next = PopulationBirthProcess.nextOrdinal(action);
                if (!PopulationBirthProcess.review(action.subject(), next - 1, action.dueAt().ticks()).equals(action) || at.compareTo(action.dueAt()) < 0)
                    throw new IllegalArgumentException("foreign or future population review");
                FrontierWorldStateSupport.settlement(state.bootstrap(), action.subject());
                var owner = new ScheduledExecutionOwner(ScheduledExecutionOwner.Kind.SETTLEMENT, action.subject());
                return Optional.of(ScheduledAdvisory.owned(owner, () -> {
                    var inputs = Inputs.capture(state, action.subject(), next, at.ticks());
                    var selected = PopulationBirthProcess.prepareReview(state, action, at.ticks());
                    return (current, now) -> {
                        if (current.bootstrap() != state.bootstrap() || now.compareTo(at) < 0
                                || !inputs.equals(Inputs.capture(current, action.subject(), next, now.ticks()))) return Optional.empty();
                        return Optional.of(new ScheduledPreparation.Ready(() -> PopulationBirthProcess.reviewEvents(current.bootstrap(), action, selected, now.ticks())));
                    };
                }));
            }
        };
    }
}
