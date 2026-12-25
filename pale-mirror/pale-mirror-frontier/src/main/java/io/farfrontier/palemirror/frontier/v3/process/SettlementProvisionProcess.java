package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Exact daily food provisioning.  One living resident needs one ordinary bread item per cycle;
 * there is no population multiplier or aggregate reserve.  An active depot is changed only by
 * the matching physical executor, while an unmaterialized depot is a legitimate COLD custody.
 */
public final class SettlementProvisionProcess {
    public static final String BREAD = "minecraft:bread";
    public static final int MAX_PHYSICAL_RECIPIENTS = ProvisionServingStation.MAX_BATCH_LIMIT;
    private SettlementProvisionProcess() { }

    public static ScheduledAction review(SubjectId settlementId, int ordinal, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:settlement-provision-review-" + suffix(settlementId) + "-" + ordinal),
                new SimInstant(dueAt), 0, settlementId, "frontier.settlement.provision.review", 1);
    }

    public static List<ProposedEvent> planReview(FrontierWorldState state, ScheduledAction action) {
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), action.subject());
        SettlementProvision current = state.humanPopulation().provision(settlement.id()); int nextOrdinal = nextReviewOrdinal(action);
        List<ProposedEvent> events = new ArrayList<>();
        events.add(schedule(review(settlement.id(), nextOrdinal,
                Math.addExact(action.dueAt().ticks(), state.bootstrap().ruleset().cadence().provisionReviewInterval()))));
        if (current.status() == SettlementProvisionStatus.IN_PROGRESS) return List.copyOf(events);
        List<SubjectId> recipients = recipients(state, settlement.id(), nextOrdinal);
        SubjectId depot = FrontierWorldState.depotId(settlement.id());
        SettlementProvision provision = SettlementProvision.started(settlement.id(), nextOrdinal, action.dueAt().ticks(), recipients.size(), recipients,
                ReferenceContainerCustody.blocksCanonicalUse(state, depot) ? List.of() : allocations(state, settlement.id(), recipients, nextOrdinal),
                servingStation(state.bootstrap(), settlement));
        events.add(new ProposedEvent(settlement.id(), new SettlementProvisionStarted(provision)));
        if (provision.status() == SettlementProvisionStatus.IN_PROGRESS) events.add(schedule(progress(provision, action.dueAt().ticks() + 1L)));
        return List.copyOf(events);
    }

    /** Derived, bounded food reserve; inventory remains the sole stock ledger. */
    public static int reserveRequirement(FrontierWorldState state, SubjectId settlementId) {
        int living = Math.toIntExact(state.humanPopulation().residents().values().stream()
                .filter(resident -> resident.settlementId().equals(settlementId))
                .filter(resident -> state.actorLocations().get(resident.id()).condition().status() == ActorLifeStatus.ALIVE).count());
        SettlementProvision provision = state.humanPopulation().provision(settlementId);
        int pending = provision.status() == SettlementProvisionStatus.IN_PROGRESS ? provision.requiredRations() - provision.fulfilledRations() : 0;
        return Math.addExact(Math.multiplyExact(living, 2), pending);
    }

    public static int availableFood(FrontierWorldState state, SubjectId settlementId) {
        SubjectId depot = FrontierWorldState.depotId(settlementId);
        if (ReferenceContainerCustody.blocksCanonicalUse(state, depot)) return 0;
        int exact = state.inventory().items().values().stream().filter(item -> BREAD.equals(item.itemKind()))
                .filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(depot))
                .mapToInt(ExactItemStack::count).reduce(0, Math::addExact);
        int fungible = state.inventory().fungibleResources().accounts().values().stream()
                .filter(account -> account.custody() instanceof ResourceCustody.Container container && container.containerId().equals(depot))
                .filter(account -> state.inventory().fungibleResources().bindings().values().stream().noneMatch(binding -> binding.accountId().equals(account.id())))
                .flatMap(account -> account.lotQuantities().entrySet().stream())
                .filter(entry -> BREAD.equals(state.inventory().fungibleResources().lots().get(entry.getKey()).itemKind()))
                .mapToInt(java.util.Map.Entry::getValue).sum();
        return Math.addExact(exact, fungible);
    }

    public static java.util.Optional<ExactItemStack> exportableBread(FrontierWorldState state, SubjectId settlementId) {
        int reserve = reserveRequirement(state, settlementId); int available = availableFood(state, settlementId); SubjectId depot = FrontierWorldState.depotId(settlementId);
        return state.inventory().items().values().stream().sorted(Comparator.comparing(ExactItemStack::id)).filter(item -> BREAD.equals(item.itemKind()))
                .filter(item -> item.custody() instanceof InventoryCustody.ContainerSlot slot && slot.containerId().equals(depot))
                .filter(item -> item.count() == 64 && available - item.count() >= reserve).findFirst();
    }

    /** COLD reserve query for ordinary food lots; physical bindings remain unavailable to planning. */
    public static java.util.Optional<FungibleResourceCustodySupport.LotAtContainer> exportableFungibleBread(FrontierWorldState state, SubjectId settlementId) {
        SubjectId depot = FrontierWorldState.depotId(settlementId);
        if (ReferenceContainerCustody.blocksCanonicalUse(state, depot)) return java.util.Optional.empty();
        int reserve = reserveRequirement(state, settlementId);
        int available = state.inventory().fungibleResources().accounts().values().stream()
                .filter(account -> account.custody() instanceof ResourceCustody.Container container && container.containerId().equals(depot))
                .filter(account -> state.inventory().fungibleResources().bindings().values().stream().noneMatch(binding -> binding.accountId().equals(account.id())))
                .flatMap(account -> account.lotQuantities().entrySet().stream())
                .filter(entry -> BREAD.equals(state.inventory().fungibleResources().lots().get(entry.getKey()).itemKind()))
                .mapToInt(java.util.Map.Entry::getValue).sum();
        if (availableFood(state, settlementId) - 64 < reserve) return java.util.Optional.empty();
        return FungibleResourceCustodySupport.firstAtContainer(state, depot, BREAD, 64).filter(lot ->
                state.inventory().fungibleResources().bindings().values().stream().noneMatch(binding -> binding.accountId().equals(lot.accountId())));
    }

    public static List<ProposedEvent> planProgress(FrontierWorldState state, ScheduledAction action) {
        SettlementProvision provision = state.humanPopulation().provision(action.subject());
        if (provision.status() != SettlementProvisionStatus.IN_PROGRESS || provision.activeIntentId().isPresent()
                || !action.id().equals(progress(provision, action.dueAt().ticks()).id())) return List.of();
        SettlementRationAllocation allocation = provision.currentAllocation(); ExactItemStack item = state.inventory().items().get(allocation.itemId());
        SubjectId depot = FrontierWorldState.depotId(provision.settlementId());
        if (ReferenceContainerCustody.blocksCanonicalUse(state, depot)) {
            return List.of(new ProposedEvent(provision.settlementId(), TerminalDiagnosticProducer.provisionConflict(provision.settlementId())));
        }
        if (allocation.fungible()) return planFungibleProgress(state, action, provision, allocation, depot);
        if (item == null || !BREAD.equals(item.itemKind()) || item.count() < allocation.count()
                || !(item.custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(depot)) {
            return List.of(new ProposedEvent(provision.settlementId(), TerminalDiagnosticProducer.provisionConflict(provision.settlementId())));
        }
        ContainerSurface surface = state.inventory().surfaces().get(depot);
        // The converted depot's visible surface is only a locator.  Its exact current
        // replica lease, rather than ACTIVE history, is the sole physical-consumption
        // authority.  During a released re-emission boundary COLD must retain the same
        // canonical path instead of preparing an unfenced physical consumption intent.
        boolean referenceDepot = ReferenceContainerCustody.isReferenceContainer(state, depot);
        boolean physicalCustody = referenceDepot && ReferenceContainerCustody.hasLiveCustody(state, depot);
        if (surface.status() == ContainerSurfaceStatus.UNMATERIALIZED || (referenceDepot && !physicalCustody)) {
            List<ProposedEvent> events = new ArrayList<>();
            events.add(new ProposedEvent(provision.settlementId(), new SettlementProvisionConsumed(provision.settlementId(), item.id(), allocation.count())));
            if (provision.nextAllocation() + 1 < provision.allocations().size()) {
                events.add(schedule(progressAfter(provision, action.dueAt().ticks() + 1L)));
            }
            return List.copyOf(events);
        }
        if (surface.status() != ContainerSurfaceStatus.ACTIVE) {
            return List.of(new ProposedEvent(provision.settlementId(), TerminalDiagnosticProducer.provisionConflict(provision.settlementId())));
        }
        PhysicalIntent intent = intent(state, provision, allocation);
        return List.of(new ProposedEvent(provision.settlementId(), new PhysicalIntentPrepared(intent)));
    }

    public static List<ProposedEvent> planTransition(FrontierWorldState state, PhysicalIntent intent, PhysicalIntentTransition transition, long now) {
        SettlementProvision provision = provisionForIntent(state, intent);
        List<ProposedEvent> events = new ArrayList<>(); events.add(new ProposedEvent(provision.settlementId(), transition));
        // Source issue and consumption are deliberately distinct durable boundaries.  A confirmed
        // issue retains the exact actor-held batch until the matching class-F serving scene
        // observes its named recipients at the retained station.
        if (transition.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART) {
            events.add(new ProposedEvent(provision.settlementId(), TerminalDiagnosticProducer.provisionConflict(provision.settlementId())));
        }
        return List.copyOf(events);
    }

    /** HOT serving observation; it may advance only the issued batch currently retained by the population owner. */
    public static List<ProposedEvent> planObservedConsumption(FrontierWorldState state, SettlementProvisionConsumed consumed, long now) {
        SettlementProvision provision = state.humanPopulation().provision(consumed.settlementId());
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        if (!consumed.itemId().equals(allocation.issuedItemId()) || consumed.count() != allocation.count()) {
            throw new IllegalArgumentException("serving observation does not match current issued provision batch");
        }
        List<ProposedEvent> events = new ArrayList<>(); events.add(new ProposedEvent(provision.settlementId(), consumed));
        if (provision.nextAllocation() + 1 < provision.allocations().size()) events.add(schedule(progressAfter(provision, now + 1L)));
        return List.copyOf(events);
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject, SettlementProvisionStarted started) {
        SettlementProvision provision = started.provision();
        if (!subject.equals(provision.settlementId()) || state.humanPopulation().provision(subject).status() == SettlementProvisionStatus.IN_PROGRESS) {
            throw new IllegalArgumentException("settlement provision start lacks an idle owner");
        }
        ExactInventory inventory = reserveFungibleAllocations(state, provision);
        HumanPopulation population = state.humanPopulation().withProvision(provision);
        if (provision.status() == SettlementProvisionStatus.SHORTAGE) population = resolveUnserved(population, provision, 0);
        return state.withInventory(inventory).withHumanPopulation(population);
    }

    /** Upgrades the retained count-only v57 start event before it reaches the current recipient-aware owner. */
    public static FrontierWorldState reduceLegacyStarted(FrontierWorldState state, SubjectId subject, LegacySettlementProvisionStarted legacy) {
        List<SubjectId> recipients = recipients(state, legacy.settlementId(), legacy.cycleOrdinal());
        if (!subject.equals(legacy.settlementId()) || legacy.requiredRations() != recipients.size() || legacy.fulfilledRations() != 0
                || legacy.nextAllocation() != 0 || legacy.status() == SettlementProvisionStatus.CONFLICT) {
            throw new IllegalArgumentException("legacy provision event cannot be losslessly upgraded");
        }
        List<SettlementRationAllocation> allocations = new ArrayList<>(); int nextRecipient = 0; int ordinal = 0;
        for (LegacySettlementProvisionStarted.LegacyAllocation allocation : legacy.allocations()) {
            int end = Math.addExact(nextRecipient, allocation.count());
            if (end > recipients.size()) throw new IllegalArgumentException("legacy provision allocation exceeds current recipients");
            allocations.add(SettlementRationAllocation.exact(rationAllocationId(legacy.settlementId(), legacy.cycleOrdinal(), ordinal++), allocation.itemId(), recipients.subList(nextRecipient, end))); nextRecipient = end;
        }
        Settlement settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), legacy.settlementId());
        SettlementProvision upgraded = SettlementProvision.started(legacy.settlementId(), legacy.cycleOrdinal(), legacy.startedAtTick(), legacy.requiredRations(),
                recipients, allocations, servingStation(state.bootstrap(), settlement));
        if (upgraded.status() != legacy.status()) throw new IllegalArgumentException("legacy provision terminal status cannot be losslessly upgraded");
        return reduceStarted(state, subject, new SettlementProvisionStarted(upgraded));
    }

    public static FrontierWorldState reduceConsumed(FrontierWorldState state, SubjectId subject, SettlementProvisionConsumed consumed) {
        SettlementProvision provision = state.humanPopulation().provision(consumed.settlementId());
        if (!subject.equals(consumed.settlementId())) throw new IllegalArgumentException("settlement provision consumption has a foreign owner");
        if (consumed.fungibleContents()) return consumeFungible(state, provision, consumed.itemId(), consumed.count());
        return consume(state, provision, consumed.itemId(), consumed.count(), false);
    }

    public static FrontierWorldState reducePrepared(FrontierWorldState state, SubjectId subject, PhysicalIntent intent) {
        SettlementProvision provision = provisionForPreparedIntent(state, intent);
        if (!subject.equals(provision.settlementId())) throw new IllegalArgumentException("settlement provision intent has a foreign owner");
        return state.withHumanPopulation(state.humanPopulation().withProvision(provision.beginPhysical(intent.id()))).preparePhysicalIntent(intent);
    }

    public static FrontierWorldState reducePhysicalConsumptionAfterInventory(FrontierWorldState state, PhysicalIntent intent, ExactItemConsumedObservation consumed) {
        SettlementProvision provision = provisionForIntent(state, intent);
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        if (!allocation.itemId().equals(consumed.itemId()) || allocation.count() != consumed.consumedCount()) {
            throw new IllegalArgumentException("physical settlement provision receipt does not match its allocation");
        }
        HumanPopulation population = feedCurrentAllocation(state.humanPopulation(), provision);
        if (provision.nextAllocation() + 1 == provision.allocations().size()) {
            population = resolveUnserved(population, provision, provision.nextAllocation() + 1);
        }
        return state.withHumanPopulation(population.withProvision(provision.consumeCurrent(consumed.itemId(), consumed.consumedCount())));
    }

    public static FrontierWorldState reduceResolved(FrontierWorldState state, SubjectId subject, SettlementProvisionResolved resolved) {
        SettlementProvision provision = state.humanPopulation().provision(resolved.settlementId());
        if (!subject.equals(resolved.settlementId()) || provision.status() != SettlementProvisionStatus.IN_PROGRESS) {
            throw new IllegalArgumentException("settlement provision resolution lacks an active owner");
        }
        SettlementProvision next = resolved.status() == SettlementProvisionStatus.CONFLICT ? provision.conflict() : provision.shortage();
        HumanPopulation population = state.humanPopulation().withProvision(next);
        return state.withHumanPopulation(resolved.status() == SettlementProvisionStatus.CONFLICT ? population
                : resolveUnserved(population, provision, provision.nextAllocation()));
    }

    private static FrontierWorldState consume(FrontierWorldState state, SettlementProvision provision, SubjectId itemId, int count, boolean physical) {
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        ExactItemStack item = state.inventory().items().get(itemId); SubjectId depot = FrontierWorldState.depotId(provision.settlementId());
        boolean issued = !allocation.fungible() && allocation.issuedItemId().equals(itemId);
        if (allocation.fungible() || allocation.count() != count || item == null || !BREAD.equals(item.itemKind()) || item.count() < count) {
            throw new IllegalArgumentException("settlement provision consumption does not match its exact food allocation");
        }
        if (issued) {
            PhysicalIntent issue = provision.activeIntentId().map(state.physicalIntents()::get).orElse(null);
            if (issue == null || issue.kind() != PhysicalIntentKind.PROVISION_SOURCE_ISSUE || issue.status() != PhysicalIntentStatus.CONFIRMED
                    || !item.custody().equals(new InventoryCustody.Actor(allocation.batchBearerId()))) {
                throw new IllegalArgumentException("recipient receipt lacks a confirmed exact source issue batch");
            }
            HumanPopulation population = feedCurrentAllocation(state.humanPopulation(), provision);
            if (provision.nextAllocation() + 1 == provision.allocations().size()) population = resolveUnserved(population, provision, provision.nextAllocation() + 1);
            return state.withInventory(state.inventory().consume(itemId, count))
                    .withHumanPopulation(population.withProvision(provision.consumeCurrent(itemId, count)));
        }
        if (!allocation.itemId().equals(itemId) || !(item.custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(depot)) {
            throw new IllegalArgumentException("settlement provision consumption does not match its depot source allocation");
        }
        ContainerSurfaceStatus surface = state.inventory().surfaces().get(depot).status();
        if (ReferenceContainerCustody.blocksCanonicalUse(state, depot)) throw new IllegalArgumentException("settlement provision cannot use conflicted depot evidence");
        boolean physicalBoundary = ReferenceContainerCustody.isReferenceContainer(state, depot)
                ? ReferenceContainerCustody.hasLiveCustody(state, depot)
                : surface == ContainerSurfaceStatus.ACTIVE;
        if (physical != physicalBoundary) throw new IllegalArgumentException("settlement provision crossed the wrong physical custody boundary");
        HumanPopulation population = feedCurrentAllocation(state.humanPopulation(), provision);
        if (provision.nextAllocation() + 1 == provision.allocations().size()) population = resolveUnserved(population, provision, provision.nextAllocation() + 1);
        return state.withInventory(state.inventory().consume(itemId, count))
                .withHumanPopulation(population.withProvision(provision.consumeCurrent(itemId, count)));
    }

    private static SettlementProvision provisionForIntent(FrontierWorldState state, PhysicalIntent intent) {
        if (intent.kind() != PhysicalIntentKind.PROVISION_SOURCE_ISSUE) throw new IllegalArgumentException("not a settlement provision source issue");
        SettlementProvision provision = state.humanPopulation().provision(intent.causeSubjectId());
        if (provision.activeIntentId().filter(intent.id()::equals).isEmpty()) throw new IllegalArgumentException("exact consumption has no active settlement provision");
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation();
        if (!intent.roles().equals(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.provisionSourceIssue(
                provision.settlementId(), allocation.allocationId(), allocation.itemId(), allocation.batchBearerId()))) {
            throw new IllegalArgumentException("settlement provision source issue names a foreign allocation");
        }
        return provision;
    }

    private static SettlementProvision provisionForPreparedIntent(FrontierWorldState state, PhysicalIntent intent) {
        if (intent.kind() != PhysicalIntentKind.PROVISION_SOURCE_ISSUE) throw new IllegalArgumentException("not a settlement provision source issue");
        SettlementProvision provision = state.humanPopulation().provision(intent.causeSubjectId());
        if (provision.status() != SettlementProvisionStatus.IN_PROGRESS || provision.activeIntentId().isPresent()) {
            throw new IllegalArgumentException("settlement provision is not ready to prepare an exact consumption");
        }
        SettlementRationAllocation allocation = provision.currentAllocation();
        if (!intent.id().equals(intent(state, provision, allocation).id())
                || !intent.roles().equals(io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.provisionSourceIssue(
                provision.settlementId(), allocation.allocationId(), allocation.itemId(), allocation.batchBearerId()))) {
            throw new IllegalArgumentException("settlement provision prepared intent names a foreign allocation");
        }
        return provision;
    }

    private static PhysicalIntent intent(FrontierWorldState state, SettlementProvision provision, SettlementRationAllocation allocation) {
        String suffix = suffix(provision.settlementId()) + "-" + provision.cycleOrdinal() + "-" + provision.nextAllocation();
        SubjectId depot = FrontierWorldState.depotId(provision.settlementId()); ContainerSurface source = state.inventory().surfaces().get(depot);
        // Source issue is anchored at the retained exact depot surface; serving will later use
        // the separately retained mess station rather than treating this withdrawal as eating.
        return new PhysicalIntent(new PhysicalIntentId("intent:settlement-provision-source-issue-" + suffix), PhysicalIntentKind.PROVISION_SOURCE_ISSUE,
                PhysicalIntentStatus.PREPARED, provision.settlementId(), io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding.provisionSourceIssue(provision.settlementId(), allocation.allocationId(), allocation.itemId(), allocation.batchBearerId()),
                new FixedPosition(FixedScalar.whole(source.position().x()), FixedScalar.whole(source.position().y()), FixedScalar.whole(source.position().z())),
                0, PhysicalPostcondition.PROVISION_SOURCE_ISSUED_OBSERVED, io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.SETTLEMENT_PROVISION);
    }

    private static List<SettlementRationAllocation> allocations(FrontierWorldState state, SubjectId settlementId, List<SubjectId> recipients, int cycleOrdinal) {
        int nextRecipient = 0; List<SettlementRationAllocation> allocations = new ArrayList<>(); SubjectId depot = FrontierWorldState.depotId(settlementId); int ordinal = 0;
        for (ExactItemStack item : state.inventory().items().values().stream().sorted(Comparator.comparing(ExactItemStack::id)).toList()) {
            if (nextRecipient == recipients.size()) break;
            if (!BREAD.equals(item.itemKind()) || !(item.custody() instanceof InventoryCustody.ContainerSlot slot) || !slot.containerId().equals(depot)) continue;
            int remainingItem = item.count();
            while (nextRecipient < recipients.size() && remainingItem > 0) {
                int count = Math.min(Math.min(recipients.size() - nextRecipient, MAX_PHYSICAL_RECIPIENTS), remainingItem);
                allocations.add(SettlementRationAllocation.exact(rationAllocationId(settlementId, cycleOrdinal, ordinal++), item.id(), recipients.subList(nextRecipient, nextRecipient + count)));
                nextRecipient += count; remainingItem -= count;
            }
        }
        if (nextRecipient == recipients.size()) return List.copyOf(allocations);
        for (CustodyAccount account : state.inventory().fungibleResources().accounts().values().stream().sorted(Comparator.comparing(CustodyAccount::id)).toList()) {
            if (nextRecipient == recipients.size() || !(account.custody() instanceof ResourceCustody.Container container) || !container.containerId().equals(depot)
                    || state.inventory().fungibleResources().bindings().values().stream().anyMatch(binding -> binding.accountId().equals(account.id()))) continue;
            for (var entry : account.lotQuantities().entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).toList()) {
                if (nextRecipient == recipients.size()) break;
                ResourceLot lot = state.inventory().fungibleResources().lots().get(entry.getKey());
                if (!BREAD.equals(lot.itemKind())) continue;
                int remainingLot = entry.getValue();
                while (nextRecipient < recipients.size() && remainingLot > 0) {
                    int count = Math.min(Math.min(recipients.size() - nextRecipient, MAX_PHYSICAL_RECIPIENTS), remainingLot);
                    SubjectId claim = rationClaimId(settlementId, cycleOrdinal, ordinal++);
                    allocations.add(SettlementRationAllocation.fungible(lot.id(), account.id(), claim,
                            recipients.subList(nextRecipient, nextRecipient + count)));
                    nextRecipient += count; remainingLot -= count;
                }
            }
        }
        return List.copyOf(allocations);
    }

    private static List<ProposedEvent> planFungibleProgress(FrontierWorldState state, ScheduledAction action, SettlementProvision provision,
                                                             SettlementRationAllocation allocation, SubjectId depot) {
        SettlementRationAllocation.FungibleSource source = allocation.fungibleSource().orElseThrow();
        CustodyAccount account = state.inventory().fungibleResources().accounts().get(source.accountId());
        ClaimAllocation claim = state.inventory().fungibleResources().claims().get(source.claimId());
        if (account == null || claim == null || !account.lotQuantities().containsKey(allocation.itemId()) || claim.quantity() != allocation.count()
                || account.claimQuantities().getOrDefault(claim.id(), 0) != allocation.count()) {
            return List.of(new ProposedEvent(provision.settlementId(), TerminalDiagnosticProducer.provisionConflict(provision.settlementId())));
        }
        if (state.inventory().fungibleResources().bindings().values().stream().anyMatch(binding -> binding.accountId().equals(account.id()))) {
            return List.of(schedule(progressAfter(provision, Math.addExact(action.dueAt().ticks(), 100L))));
        }
        List<ProposedEvent> events = new ArrayList<>();
        events.add(new ProposedEvent(provision.settlementId(), new SettlementProvisionConsumed(provision.settlementId(), allocation.itemId(), allocation.count(), true)));
        if (provision.nextAllocation() + 1 < provision.allocations().size()) events.add(schedule(progressAfter(provision, action.dueAt().ticks() + 1L)));
        return List.copyOf(events);
    }

    private static ExactInventory reserveFungibleAllocations(FrontierWorldState state, SettlementProvision provision) {
        FungibleResourceLedger resources = state.inventory().fungibleResources();
        for (SettlementRationAllocation allocation : provision.allocations()) if (allocation.fungible()) {
            SettlementRationAllocation.FungibleSource source = allocation.fungibleSource().orElseThrow();
            ResourceLot lot = resources.lots().get(allocation.itemId()); CustodyAccount account = resources.accounts().get(source.accountId());
            if (lot == null || account == null || !lot.economicOwnerId().equals(provision.settlementId()) || !BREAD.equals(lot.itemKind())
                    || account.lotQuantities().getOrDefault(lot.id(), 0) < allocation.count()) {
                throw new IllegalArgumentException("fungible ration allocation lacks current owned food custody");
            }
            resources = resources.reserve(new ClaimAllocation(source.claimId(), provision.settlementId(), provision.settlementId(), BREAD, allocation.count()), account.id());
        }
        return state.inventory().withFungibleResources(resources);
    }

    private static FrontierWorldState consumeFungible(FrontierWorldState state, SettlementProvision provision, SubjectId lotId, int count) {
        SettlementRationAllocation allocation = provision.currentOrActiveAllocation(); SubjectId depot = FrontierWorldState.depotId(provision.settlementId());
        if (!allocation.fungible() || !allocation.itemId().equals(lotId) || allocation.count() != count) {
            throw new IllegalArgumentException("settlement provision consumption does not match its fungible food allocation");
        }
        SettlementRationAllocation.FungibleSource source = allocation.fungibleSource().orElseThrow();
        CustodyAccount account = state.inventory().fungibleResources().accounts().get(source.accountId()); ResourceLot lot = state.inventory().fungibleResources().lots().get(lotId);
        if (ReferenceContainerCustody.blocksCanonicalUse(state, depot) || account == null || lot == null || !BREAD.equals(lot.itemKind())
                || !(account.custody() instanceof ResourceCustody.Container container) || !container.containerId().equals(depot)
                || state.inventory().fungibleResources().bindings().values().stream().anyMatch(binding -> binding.accountId().equals(account.id()))) {
            throw new IllegalArgumentException("fungible provision crossed the wrong physical custody boundary");
        }
        FungibleResourceLedger resources = state.inventory().fungibleResources().destroy(account.id(), java.util.Map.of(lotId, count), java.util.Map.of(source.claimId(), count));
        HumanPopulation population = feedCurrentAllocation(state.humanPopulation(), provision);
        if (provision.nextAllocation() + 1 == provision.allocations().size()) population = resolveUnserved(population, provision, provision.nextAllocation() + 1);
        return state.withInventory(state.inventory().withFungibleResources(resources)).withHumanPopulation(population.withProvision(provision.consumeCurrent(lotId, count)));
    }

    private static SubjectId rationClaimId(SubjectId settlementId, int cycle, int ordinal) {
        return new SubjectId("claim:provision-" + suffix(settlementId) + "-" + cycle + "-" + ordinal);
    }
    private static SubjectId rationAllocationId(SubjectId settlementId, int cycle, int ordinal) {
        return new SubjectId("allocation:provision-" + suffix(settlementId) + "-" + cycle + "-" + ordinal);
    }

    private static ProvisionServingStation servingStation(FrontierBootstrap bootstrap, Settlement settlement) {
        SettlementStructure facility = settlement.structures().stream().filter(structure -> structure.kind() == StructureKind.HALL)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("settlement provision has no semantic mess facility"));
        // A Hall anchor is its immutable structural centre, not necessarily a traversable
        // body column.  Serving belongs at the Hall's declared public route port, shared with
        // resident ingress and audited traversal; a physical executor must never invent an
        // interior shortcut merely because the allocation is valid.
        return new ProvisionServingStation(facility.id(), SettlementAccessPort.forHall(facility).routeFloor(), MAX_PHYSICAL_RECIPIENTS);
    }

    /** Rotating exact order keeps a persistent shortage from always selecting lexicographically first residents. */
    private static List<SubjectId> recipients(FrontierWorldState state, SubjectId settlementId, int cycleOrdinal) {
        List<SubjectId> values = state.humanPopulation().residents().values().stream().filter(resident -> resident.settlementId().equals(settlementId))
                .filter(resident -> state.actorLocations().get(resident.id()).condition().status() == ActorLifeStatus.ALIVE)
                .map(ResidentProfile::id).sorted().collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        if (values.isEmpty()) return List.of();
        java.util.Collections.rotate(values, -Math.floorMod(cycleOrdinal - 1, values.size()));
        return List.copyOf(values);
    }

    private static HumanPopulation feedCurrentAllocation(HumanPopulation population, SettlementProvision provision) {
        for (SubjectId residentId : provision.currentOrActiveAllocation().recipientIds()) {
            population = population.resolveNutrition(residentId, provision.cycleOrdinal(), true);
        }
        return population;
    }

    /** Only allocations already confirmed by this cycle count as food actually eaten. */
    private static HumanPopulation resolveUnserved(HumanPopulation population, SettlementProvision provision, int confirmedAllocationCount) {
        if (confirmedAllocationCount < 0 || confirmedAllocationCount > provision.allocations().size()) {
            throw new IllegalArgumentException("invalid confirmed provision allocation count");
        }
        java.util.Set<SubjectId> served = provision.allocations().subList(0, confirmedAllocationCount).stream()
                .flatMap(allocation -> allocation.recipientIds().stream())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        for (SubjectId residentId : provision.recipientIds()) if (!served.contains(residentId)) population = population.resolveNutrition(residentId, provision.cycleOrdinal(), false);
        return population;
    }

    private static ScheduledAction progress(SettlementProvision provision, long dueAt) {
        return progress(provision.settlementId(), provision.cycleOrdinal(), provision.nextAllocation(), dueAt);
    }

    private static ScheduledAction progressAfter(SettlementProvision provision, long dueAt) {
        return progress(provision.settlementId(), provision.cycleOrdinal(), Math.addExact(provision.nextAllocation(), 1), dueAt);
    }

    private static ScheduledAction progress(SubjectId settlementId, int cycleOrdinal, int allocationOrdinal, long dueAt) {
        return new ScheduledAction(new ScheduleId("schedule:settlement-provision-progress-" + suffix(settlementId) + "-" + cycleOrdinal + "-" + allocationOrdinal),
                new SimInstant(dueAt), 0, settlementId, "frontier.settlement.provision.progress", 1);
    }

    private static ProposedEvent schedule(ScheduledAction action) { return new ProposedEvent(action.subject(), new ScheduleEffect.Created(action)); }
    private static int nextReviewOrdinal(ScheduledAction action) {
        String prefix = "schedule:settlement-provision-review-" + suffix(action.subject()) + "-";
        if (!action.id().value().startsWith(prefix)) throw new IllegalStateException("settlement provision review has invalid stable identity");
        return Math.addExact(Integer.parseInt(action.id().value().substring(prefix.length())), 1);
    }
    private static String suffix(SubjectId settlementId) { return settlementId.value().substring("settlement:".length()); }
}
