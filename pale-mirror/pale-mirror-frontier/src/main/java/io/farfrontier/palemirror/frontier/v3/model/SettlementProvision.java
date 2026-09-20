package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * One settlement's current exact daily food cycle.  The amounts are allocations against named
 * item stacks, not a second food ledger: every fulfilled ration removes the same exact item
 * count from {@link ExactInventory}.
 */
public record SettlementProvision(SubjectId settlementId, int cycleOrdinal, long startedAtTick, int requiredRations,
                                  int fulfilledRations, List<SubjectId> recipientIds, List<SettlementRationAllocation> allocations, int nextAllocation,
                                  SettlementProvisionStatus status, Optional<PhysicalIntentId> activeIntentId,
                                  Map<SubjectId, ProvisionRecipientStage> recipientStages,
                                  Optional<ProvisionServingStation> servingStation) {
    public SettlementProvision {
        Objects.requireNonNull(settlementId, "provision settlement");
        if (cycleOrdinal < 0 || startedAtTick < 0 || requiredRations < 0 || fulfilledRations < 0 || fulfilledRations > requiredRations) {
            throw new IllegalArgumentException("invalid settlement provision counters");
        }
        recipientIds = List.copyOf(Objects.requireNonNull(recipientIds, "provision recipients")); allocations = List.copyOf(allocations);
        if (recipientIds.size() > HumanPopulation.MAX_RESIDENTS) throw new IllegalArgumentException("settlement provision recipient retention limit exceeded");
        if (recipientIds.size() != requiredRations || recipientIds.stream().distinct().count() != recipientIds.size()) {
            throw new IllegalArgumentException("settlement provision recipients must exactly name every required ration");
        }
        if (allocations.size() > HumanPopulation.MAX_RESIDENTS) {
            throw new IllegalArgumentException("settlement provision allocation retention limit exceeded");
        }
        if (nextAllocation < 0 || nextAllocation > allocations.size()) throw new IllegalArgumentException("invalid provision allocation cursor");
        if (allocations.stream().map(SettlementRationAllocation::identity).distinct().count() != allocations.size()) {
            throw new IllegalArgumentException("one provision cycle may allocate each exact item or claim once");
        }
        List<SubjectId> allocatedRecipients = allocations.stream().flatMap(allocation -> allocation.recipientIds().stream()).toList();
        if (allocatedRecipients.stream().distinct().count() != allocatedRecipients.size() || !recipientIds.containsAll(allocatedRecipients)) {
            throw new IllegalArgumentException("provision allocations must name distinct current-cycle recipients");
        }
        Objects.requireNonNull(status, "provision status"); Objects.requireNonNull(activeIntentId, "provision active intent");
        int allocated = allocations.stream().mapToInt(SettlementRationAllocation::count).sum();
        if (allocated > requiredRations || (status == SettlementProvisionStatus.IN_PROGRESS && fulfilledRations > allocated)) {
            throw new IllegalArgumentException("invalid settlement provision allocation total");
        }
        Objects.requireNonNull(servingStation, "provision serving station");
        if (status == SettlementProvisionStatus.IN_PROGRESS && servingStation.isEmpty()) {
            throw new IllegalArgumentException("active provision must retain its semantic serving station");
        }
        if (status == SettlementProvisionStatus.IN_PROGRESS && nextAllocation == allocations.size() && activeIntentId.isEmpty()) {
            throw new IllegalArgumentException("completed provision allocation may not remain in progress");
        }
        if (status != SettlementProvisionStatus.IN_PROGRESS && (activeIntentId.isPresent() || !allocations.isEmpty() || nextAllocation != 0)) {
            throw new IllegalArgumentException("terminal provision state may not retain an active physical intent");
        }
        LinkedHashMap<SubjectId, ProvisionRecipientStage> stages = new LinkedHashMap<>();
        Objects.requireNonNull(recipientStages, "provision recipient stages").forEach((recipient, stage) ->
                stages.put(Objects.requireNonNull(recipient, "provision stage recipient"), Objects.requireNonNull(stage, "provision recipient stage")));
        if (!stages.keySet().equals(new java.util.LinkedHashSet<>(recipientIds))) {
            throw new IllegalArgumentException("provision stages must retain every exact recipient once");
        }
        if (fulfilledRations != stages.values().stream().filter(stage -> stage == ProvisionRecipientStage.CONSUMED).count()) {
            throw new IllegalArgumentException("provision fulfilled count must equal exact consumed recipients");
        }
        if (status != SettlementProvisionStatus.IN_PROGRESS && stages.values().stream().anyMatch(stage -> !stage.terminal())) {
            throw new IllegalArgumentException("terminal provision cannot retain an unfinished recipient");
        }
        recipientStages = Map.copyOf(stages);
    }

    /** Compatibility constructor for the old count-only lifecycle bytes. */
    public SettlementProvision(SubjectId settlementId, int cycleOrdinal, long startedAtTick, int requiredRations,
                               int fulfilledRations, List<SubjectId> recipientIds, List<SettlementRationAllocation> allocations, int nextAllocation,
                               SettlementProvisionStatus status, Optional<PhysicalIntentId> activeIntentId) {
        this(settlementId, cycleOrdinal, startedAtTick, requiredRations, fulfilledRations, recipientIds, allocations, nextAllocation, status,
                activeIntentId, inferredStages(recipientIds, allocations, nextAllocation, status), Optional.empty());
    }

    public static SettlementProvision idle(SubjectId settlementId) {
        return new SettlementProvision(settlementId, 0, 0L, 0, 0, List.of(), List.of(), 0, SettlementProvisionStatus.IDLE, Optional.empty(), Map.of(), Optional.empty());
    }

    public static SettlementProvision started(SubjectId settlementId, int cycleOrdinal, long tick, int required,
                                       List<SubjectId> recipientIds, List<SettlementRationAllocation> allocations, ProvisionServingStation station) {
        Objects.requireNonNull(station, "provision serving station");
        if (allocations.isEmpty()) {
            return new SettlementProvision(settlementId, cycleOrdinal, tick, required, 0, recipientIds, List.of(), 0,
                    SettlementProvisionStatus.SHORTAGE, Optional.empty(), stages(recipientIds, ProvisionRecipientStage.MISSED), Optional.of(station));
        }
        return new SettlementProvision(settlementId, cycleOrdinal, tick, required, 0, recipientIds, allocations, 0,
                SettlementProvisionStatus.IN_PROGRESS, Optional.empty(), stages(recipientIds, ProvisionRecipientStage.SCHEDULED), Optional.of(station));
    }

    /** Terminal shortage compatibility only; active modern provision must name its serving station. */
    public static SettlementProvision started(SubjectId settlementId, int cycleOrdinal, long tick, int required,
                                               List<SubjectId> recipientIds, List<SettlementRationAllocation> allocations) {
        if (!allocations.isEmpty()) throw new IllegalArgumentException("active provision requires a retained serving station");
        return new SettlementProvision(settlementId, cycleOrdinal, tick, required, 0, recipientIds, List.of(), 0,
                SettlementProvisionStatus.SHORTAGE, Optional.empty(), stages(recipientIds, ProvisionRecipientStage.MISSED), Optional.empty());
    }

    public SettlementRationAllocation currentAllocation() {
        if (status != SettlementProvisionStatus.IN_PROGRESS || activeIntentId.isPresent() || nextAllocation >= allocations.size()) {
            throw new IllegalStateException("settlement provision has no ready allocation");
        }
        return allocations.get(nextAllocation);
    }

    public SettlementProvision beginPhysical(PhysicalIntentId intentId) {
        if (status != SettlementProvisionStatus.IN_PROGRESS || activeIntentId.isPresent()) throw new IllegalStateException("provision is not ready for physical consumption");
        return new SettlementProvision(settlementId, cycleOrdinal, startedAtTick, requiredRations, fulfilledRations, recipientIds, allocations,
                nextAllocation, status, Optional.of(Objects.requireNonNull(intentId, "provision intent")),
                withCurrentStage(ProvisionRecipientStage.SERVED), servingStation);
    }

    public SettlementProvision consumeCurrent(SubjectId itemId, int count) {
        SettlementRationAllocation allocation = currentOrActiveAllocation();
        boolean source = allocation.itemId().equals(itemId);
        boolean issued = !allocation.fungible() && allocation.issuedItemId().equals(itemId);
        if ((!source && !issued) || allocation.count() != count) throw new IllegalArgumentException("provision receipt does not match current allocation");
        int fulfilled = Math.addExact(fulfilledRations, count); int next = Math.addExact(nextAllocation, 1);
        if (next < allocations.size()) return new SettlementProvision(settlementId, cycleOrdinal, startedAtTick, requiredRations, fulfilled,
                recipientIds, allocations, next, SettlementProvisionStatus.IN_PROGRESS, Optional.empty(),
                withCurrentStage(ProvisionRecipientStage.CONSUMED), servingStation);
        return new SettlementProvision(settlementId, cycleOrdinal, startedAtTick, requiredRations, fulfilled, recipientIds, List.of(), 0,
                fulfilled == requiredRations ? SettlementProvisionStatus.SECURE : SettlementProvisionStatus.RATIONED, Optional.empty(),
                finishCurrent(ProvisionRecipientStage.CONSUMED, ProvisionRecipientStage.MISSED), servingStation);
    }

    public SettlementProvision shortage() {
        if (status != SettlementProvisionStatus.IN_PROGRESS || activeIntentId.isPresent()) throw new IllegalStateException("provision is not ready for shortage resolution");
        return new SettlementProvision(settlementId, cycleOrdinal, startedAtTick, requiredRations, fulfilledRations, recipientIds, List.of(), 0,
                fulfilledRations == 0 ? SettlementProvisionStatus.SHORTAGE : SettlementProvisionStatus.RATIONED, Optional.empty(),
                finishCurrent(ProvisionRecipientStage.SERVED, ProvisionRecipientStage.MISSED), servingStation);
    }

    public SettlementProvision conflict() {
        if (status != SettlementProvisionStatus.IN_PROGRESS) throw new IllegalStateException("only current provision can conflict");
        return new SettlementProvision(settlementId, cycleOrdinal, startedAtTick, requiredRations, fulfilledRations, recipientIds, List.of(), 0,
                SettlementProvisionStatus.CONFLICT, Optional.empty(),
                finishCurrent(ProvisionRecipientStage.SERVED, ProvisionRecipientStage.CONFLICTED), servingStation);
    }

    public SettlementRationAllocation currentOrActiveAllocation() {
        if (status != SettlementProvisionStatus.IN_PROGRESS || nextAllocation >= allocations.size()) throw new IllegalStateException("provision has no active allocation");
        return allocations.get(nextAllocation);
    }

    private Map<SubjectId, ProvisionRecipientStage> withCurrentStage(ProvisionRecipientStage stage) {
        LinkedHashMap<SubjectId, ProvisionRecipientStage> next = new LinkedHashMap<>(recipientStages);
        currentOrActiveAllocation().recipientIds().forEach(recipient -> next.put(recipient, stage));
        return next;
    }

    private Map<SubjectId, ProvisionRecipientStage> finishCurrent(ProvisionRecipientStage current, ProvisionRecipientStage remaining) {
        LinkedHashMap<SubjectId, ProvisionRecipientStage> next = new LinkedHashMap<>(recipientStages);
        if (nextAllocation < allocations.size()) allocations.get(nextAllocation).recipientIds().forEach(recipient -> next.put(recipient, current));
        next.replaceAll((recipient, stage) -> stage.terminal() ? stage : remaining);
        return next;
    }

    private static Map<SubjectId, ProvisionRecipientStage> stages(List<SubjectId> recipients, ProvisionRecipientStage stage) {
        LinkedHashMap<SubjectId, ProvisionRecipientStage> values = new LinkedHashMap<>();
        recipients.forEach(recipient -> values.put(recipient, stage));
        return values;
    }

    private static Map<SubjectId, ProvisionRecipientStage> inferredStages(List<SubjectId> recipients, List<SettlementRationAllocation> allocations,
                                                                            int nextAllocation, SettlementProvisionStatus status) {
        if (status == SettlementProvisionStatus.IDLE) return Map.of();
        LinkedHashMap<SubjectId, ProvisionRecipientStage> values = new LinkedHashMap<>();
        recipients.forEach(recipient -> values.put(recipient, status == SettlementProvisionStatus.SHORTAGE ? ProvisionRecipientStage.MISSED
                : status == SettlementProvisionStatus.CONFLICT ? ProvisionRecipientStage.CONFLICTED : ProvisionRecipientStage.SCHEDULED));
        for (int index = 0; index < Math.min(nextAllocation, allocations.size()); index++) {
            allocations.get(index).recipientIds().forEach(recipient -> values.put(recipient, ProvisionRecipientStage.CONSUMED));
        }
        if (status != SettlementProvisionStatus.IN_PROGRESS) values.replaceAll((recipient, stage) -> stage.terminal() ? stage
                : status == SettlementProvisionStatus.CONFLICT ? ProvisionRecipientStage.CONFLICTED : ProvisionRecipientStage.MISSED);
        return values;
    }
}
