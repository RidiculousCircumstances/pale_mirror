package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.ProposedEvent;
import io.farfrontier.palemirror.frontier.v3.api.FixedPosition;
import io.farfrontier.palemirror.frontier.v3.api.FixedScalar;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntent;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentRoleBinding;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentKind;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentStatus;
import io.farfrontier.palemirror.frontier.v3.api.PhysicalPostcondition;
import io.farfrontier.palemirror.frontier.v3.api.ScheduleId;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduleEffect;
import io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAction;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** Executes exact-biomass growth only as the durable task of the one hive economy. */
public final class HiveGrowthProcess {
    private static final String BIOMASS = "minecraft:rotten_flesh";
    private HiveGrowthProcess() { }

    static FrontierScheduledPlanner startPlanner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return planStart(state, action);
            }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                    FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var task = task(state, action.subject(), StrategicTaskStatus.PENDING);
                if (!task.ownerId().equals(state.bootstrap().hive().id()))
                    throw new IllegalArgumentException("growth admission has a foreign hive");
                var owner = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.HIVE, task.ownerId());
                return Optional.of(DeadlineScheduledAdvice.capture(owner, state, action, at,
                        current -> HiveGrowthStartInputs.capture(current, action.subject()), () -> planStart(state, action)));
            }
        };
    }

    /** The colony, exact task, consumption receipt and absent newborn are all
     * inputs of completion. Unrelated settlement inventory is not an input. */
    private record CompletionInputs(FrontierBootstrap bootstrap, HiveColony colony, StrategicTask task, PhysicalIntent consumption,
            boolean exactBiomassPresent, boolean fungibleBiomassPresent, ActorLocation newborn) {
        static CompletionInputs capture(FrontierWorldState state, SubjectId jobId) {
            var job = state.hiveColony().growthJobs().get(jobId);
            return new CompletionInputs(state.bootstrap(), state.hiveColony(), job == null ? null : state.strategicPlans().tasks().get(job.taskId()),
                    job == null ? null : state.physicalIntents().get(job.consumptionIntentId()),
                    job != null && state.inventory().items().containsKey(job.consumedItemId()),
                    job != null && state.inventory().fungibleResources().lots().containsKey(job.consumedItemId()),
                    job == null ? null : state.actorLocations().get(job.bioform().id()));
        }
    }

    static FrontierScheduledPlanner completionPlanner() {
        return new FrontierScheduledPlanner() {
            @Override public boolean admissionInPreparation(ScheduledAction action) { return true; }
            @Override public List<ProposedEvent> plan(FrontierWorldState state, ScheduledAction action) {
                return planCompletion(state, action);
            }
            @Override public Optional<io.farfrontier.palemirror.frontier.v3.kernel.ScheduledAdvisory<FrontierWorldState>> advice(
                    FrontierWorldState state, ScheduledAction action, SimInstant at) {
                var job = java.util.Objects.requireNonNull(state.hiveColony().growthJobs().get(action.subject()), "retained hive growth");
                if (!job.hiveId().equals(state.bootstrap().hive().id()))
                    throw new IllegalArgumentException("growth completion has a foreign hive");
                var owner = new io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner(
                        io.farfrontier.palemirror.frontier.v3.kernel.ScheduledExecutionOwner.Kind.HIVE, job.hiveId());
                return Optional.of(DeadlineScheduledAdvice.capture(owner, state, action, at,
                        current -> CompletionInputs.capture(current, action.subject()), () -> planCompletion(state, action)));
            }
        };
    }

    public static ScheduledAction start(StrategicTask task, long dueAt) {
        if (task.kind() != StrategicTaskKind.GROW_HIVE_ORGANISM) throw new IllegalArgumentException("invalid hive growth task schedule");
        return new ScheduledAction(new ScheduleId("schedule:hive-growth-task-start-" + task.id().value().replace(':', '-')), new SimInstant(dueAt), 0,
                task.id(), "frontier.hive.growth.task.start", 1);
    }

    public static List<ProposedEvent> planStart(FrontierWorldState state, ScheduledAction action) {
        StrategicTask task = task(state, action.subject(), StrategicTaskStatus.PENDING);
        SubjectId hive = state.bootstrap().hive().id();
        if (!hive.equals(task.ownerId())) throw new IllegalStateException("hive growth task has a foreign owner");
        boolean capacity = state.hiveColony().growthJobs().isEmpty() && state.hiveColony().addedOrgans().size() < HiveColony.MAX_ADDED_ORGANS
                && state.hiveColony().spawnedBioforms().size() < HiveColony.MAX_SPAWNED_BIOFORMS;
        int ordinal = state.strategicPlans().objectives().get(task.objectiveId()).decisionOrdinal();
        HiveNest nest = targetNest(state, ordinal);
        SubjectId targetStore = storeForNest(state, nest);
        if (ReferenceContainerCustody.blocksCanonicalUse(state, targetStore)) return List.of(transition(task, StrategicTaskStatus.BLOCKED));
        Optional<FungibleResourceCustodySupport.LotAtContainer> fungibleBiomass = FungibleResourceCustodySupport.firstAtContainer(state, targetStore, BIOMASS, 64);
        Optional<ExactItemStack> biomass = state.inventory().items().values().stream().sorted(Comparator.comparing(ExactItemStack::id))
                .filter(item -> BIOMASS.equals(item.itemKind()) && item.custody() instanceof InventoryCustody.ContainerSlot slot
                        && slot.containerId().equals(targetStore)).findFirst();
        if (!capacity) return List.of(transition(task, StrategicTaskStatus.BLOCKED));
        if (fungibleBiomass.isEmpty() && biomass.isEmpty()) {
            if (state.hiveColony().nutrientTransfers().values().stream().anyMatch(transfer -> transfer.requesterTaskId().equals(task.id()))) return List.of();
            Optional<FungibleResourceCustodySupport.LotAtContainer> remoteFungible = state.inventory().fungibleResources().accounts().values().stream()
                    .filter(account -> account.custody() instanceof ResourceCustody.Container container && state.isHiveStore(container.containerId())
                            && !container.containerId().equals(targetStore) && !ReferenceContainerCustody.blocksCanonicalUse(state, container.containerId()))
                    .flatMap(account -> account.lotQuantities().entrySet().stream().map(entry -> new FungibleResourceCustodySupport.LotAtContainer(account.id(),
                            state.inventory().fungibleResources().lots().get(entry.getKey()), entry.getValue())))
                    .filter(value -> BIOMASS.equals(value.lot().itemKind()) && value.quantity() >= 64).sorted(Comparator.comparing(value -> value.lot().id())).findFirst();
            Optional<ExactItemStack> remote = state.inventory().items().values().stream().sorted(Comparator.comparing(ExactItemStack::id))
                    .filter(item -> BIOMASS.equals(item.itemKind()) && item.count() == 64 && item.custody() instanceof InventoryCustody.ContainerSlot slot
                            && state.isHiveStore(slot.containerId()) && !slot.containerId().equals(targetStore)
                            && !ReferenceContainerCustody.blocksCanonicalUse(state, slot.containerId())).findFirst();
            if (remoteFungible.isEmpty() && remote.isEmpty() || state.inventory().firstFreeSlot(targetStore).isEmpty()) return List.of(transition(task, StrategicTaskStatus.BLOCKED));
            HiveNutrientTransfer transfer = remoteFungible.map(value -> HiveNutrientTransferProcess.create(state, task, value, targetStore,
                    state.inventory().firstFreeSlot(targetStore).getAsInt())).orElseGet(() -> HiveNutrientTransferProcess.create(state, task, remote.orElseThrow(), targetStore,
                    state.inventory().firstFreeSlot(targetStore).getAsInt()));
            if (ReferenceContainerCustody.blocksCanonicalUse(state, transfer.sourceStoreId())
                    || ReferenceContainerCustody.blocksCanonicalUse(state, transfer.targetStoreId())) {
                return List.of(transition(task, StrategicTaskStatus.BLOCKED));
            }
            return HiveNutrientTransferProcess.startEvents(state, transfer, action.dueAt().ticks());
        }
        SubjectId sourceStore = fungibleBiomass.map(ignored -> targetStore).orElseGet(() -> ((InventoryCustody.ContainerSlot) biomass.orElseThrow().custody()).containerId());
        if (ReferenceContainerCustody.blocksCanonicalUse(state, sourceStore)) return List.of(transition(task, StrategicTaskStatus.BLOCKED));
        HiveGrowthJob job = fungibleBiomass.map(value -> growthJob(task, hive, nest, value, ordinal)).orElseGet(() -> growthJob(task, hive, nest, biomass.orElseThrow(), ordinal));
        // A serialized surface is only prior projection evidence.  COLD remains eligible until
        // the exact currently observed store has a live custody epoch.
        if (!ReferenceContainerCustody.hasLiveCustody(state, sourceStore)) {
            return List.of(transition(task, StrategicTaskStatus.ACTIVE), new ProposedEvent(hive, new HiveGrowthStarted(job)),
                    new ProposedEvent(hive, new HiveGrowthBiomassConsumed(job.id(), job.consumedItemId())), schedule(complete(job, action.dueAt().ticks() + 200L)));
        }
        PhysicalIntent intent = new PhysicalIntent(job.consumptionIntentId(), PhysicalIntentKind.EXACT_ITEM_CONSUMPTION,
                PhysicalIntentStatus.PREPARED, job.id(), PhysicalIntentRoleBinding.hiveGrowthConsumption(job.id(), job.consumedItemId()),
                new FixedPosition(FixedScalar.whole(nest.anchor().x()), FixedScalar.whole(nest.anchor().y()), FixedScalar.whole(nest.anchor().z())), 0,
                PhysicalPostcondition.EXACT_ITEM_CONSUMED_OBSERVED, io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentLifecycleOwner.HIVE_GROWTH);
        return List.of(transition(task, StrategicTaskStatus.ACTIVE), new ProposedEvent(hive, new HiveGrowthStarted(job)),
                new ProposedEvent(hive, new PhysicalIntentPrepared(intent)));
    }

    public static List<ProposedEvent> planCompletion(FrontierWorldState state, ScheduledAction action) {
        HiveGrowthJob job = state.hiveColony().growthJobs().get(action.subject());
        if (job == null) throw new IllegalStateException("hive growth completion has no active job: " + action.subject().value());
        StrategicTask task = activeTask(state, job);
        PhysicalIntent consumption = state.physicalIntents().get(job.consumptionIntentId());
        if (consumption == null) {
            if (job.inputHold() instanceof HiveGrowthInputHold.FungibleCold && state.inventory().fungibleResources().lots().containsKey(job.consumedItemId())) {
                throw new IllegalStateException("cold hive growth completion retains its fungible biomass");
            }
            if (job.inputHold() instanceof HiveGrowthInputHold.Exact && state.inventory().items().containsKey(job.consumedItemId())) {
                throw new IllegalStateException("cold hive growth completion retains its exact biomass");
            }
        } else if (consumption.status() != PhysicalIntentStatus.CONFIRMED) {
            throw new IllegalStateException("hive growth completion has no confirmed biomass receipt");
        }
        return List.of(new ProposedEvent(job.hiveId(), new HiveGrowthCompleted(job.id(),
                new io.farfrontier.palemirror.frontier.v3.api.ActorBirthIdentity(job.bioform().id(),
                        io.farfrontier.palemirror.frontier.v3.api.ActorBirthIdentity.Kind.BIOFORM))), transition(task, StrategicTaskStatus.COMPLETED));
    }

    public static FrontierWorldState reduceStarted(FrontierWorldState state, SubjectId subject, HiveGrowthStarted started) {
        HiveGrowthJob job = started.job();
        if (job.inputHold() instanceof HiveGrowthInputHold.FungibleCold held) return reduceFungibleStarted(state, subject, job, held);
        ExactItemStack input = state.inventory().items().get(job.consumedItemId());
        if (!subject.equals(job.hiveId()) || input == null || !BIOMASS.equals(input.itemKind()) || input.count() != 64) throw new IllegalArgumentException("hive growth start lacks exact biomass");
        if (!(input.custody() instanceof InventoryCustody.ContainerSlot slot)
                || !HiveStorageSupport.operationalNestForStore(state, slot.containerId()).id().equals(job.nestId())) {
            throw new IllegalArgumentException("hive growth start crosses nest-local biomass custody");
        }
        if (ReferenceContainerCustody.blocksCanonicalUse(state, slot.containerId())) throw new IllegalArgumentException("hive growth start cannot use conflicted store evidence");
        activeTask(state, job); return state.startHiveGrowth(job);
    }

    public static FrontierWorldState reduceConsumed(FrontierWorldState state, SubjectId subject, HiveGrowthBiomassConsumed consumed) {
        HiveGrowthJob job = state.hiveColony().growthJobs().get(consumed.jobId());
        if (job == null || !subject.equals(job.hiveId()) || !job.consumedItemId().equals(consumed.itemId())) {
            throw new IllegalArgumentException("cold hive growth consumption has no matching job");
        }
        if (job.inputHold() instanceof HiveGrowthInputHold.FungibleCold held) return reduceFungibleConsumed(state, subject, job, consumed, held);
        ExactItemStack item = state.inventory().items().get(consumed.itemId());
        if (item == null || !BIOMASS.equals(item.itemKind()) || item.count() != 64 || !(item.custody() instanceof InventoryCustody.ContainerSlot slot)
                || !state.isHiveStore(slot.containerId()) || ReferenceContainerCustody.hasLiveCustody(state, slot.containerId())) {
            throw new IllegalArgumentException("cold hive growth consumption bypasses its exact inactive store");
        }
        if (ReferenceContainerCustody.blocksCanonicalUse(state, slot.containerId())) throw new IllegalArgumentException("cold hive growth consumption cannot use conflicted store evidence");
        if (!HiveStorageSupport.operationalNestForStore(state, slot.containerId()).id().equals(job.nestId())) {
            throw new IllegalArgumentException("cold hive growth consumption crosses nest-local biomass custody");
        }
        activeTask(state, job); return state.consumeHiveGrowthBiomass(job.id(), item.id());
    }

    private static FrontierWorldState reduceFungibleStarted(FrontierWorldState state, SubjectId subject, HiveGrowthJob job,
                                                             HiveGrowthInputHold.FungibleCold held) {
        if (!subject.equals(job.hiveId())) throw new IllegalArgumentException("fungible hive growth has a foreign owner");
        CustodyAccount account = state.inventory().fungibleResources().accounts().get(held.accountId());
        ResourceLot lot = state.inventory().fungibleResources().lots().get(held.itemId());
        if (account == null || lot == null || !(account.custody() instanceof ResourceCustody.Container store)
                || !BIOMASS.equals(lot.itemKind()) || lot.quantity() < 64 || !lot.economicOwnerId().equals(job.hiveId())
                || account.lotQuantities().getOrDefault(lot.id(), 0) < 64 || !state.isHiveStore(store.containerId())
                || !HiveStorageSupport.operationalNestForStore(state, store.containerId()).id().equals(job.nestId())
                || state.inventory().fungibleResources().claims().containsKey(held.claimId())) {
            throw new IllegalArgumentException("fungible hive growth start lacks inactive nest-local biomass custody");
        }
        activeTask(state, job); return state.startFungibleHiveGrowth(job);
    }

    private static FrontierWorldState reduceFungibleConsumed(FrontierWorldState state, SubjectId subject, HiveGrowthJob job,
                                                              HiveGrowthBiomassConsumed consumed, HiveGrowthInputHold.FungibleCold held) {
        if (!subject.equals(job.hiveId()) || !held.itemId().equals(consumed.itemId())) {
            throw new IllegalArgumentException("fungible hive biomass consumption has no matching job");
        }
        CustodyAccount account = state.inventory().fungibleResources().accounts().get(held.accountId());
        ClaimAllocation claim = state.inventory().fungibleResources().claims().get(held.claimId());
        ResourceLot lot = state.inventory().fungibleResources().lots().get(held.itemId());
        if (account == null || lot == null || claim == null || !(account.custody() instanceof ResourceCustody.Container store)
                || !BIOMASS.equals(lot.itemKind()) || lot.quantity() < 64 || claim.quantity() != 64
                || claim.purpose() != ClaimPurpose.HIVE_GROWTH || !claim.claimantId().equals(job.id())
                || !state.isHiveStore(store.containerId()) || ReferenceContainerCustody.hasLiveCustody(state, store.containerId())
                || !HiveStorageSupport.operationalNestForStore(state, store.containerId()).id().equals(job.nestId())) {
            throw new IllegalArgumentException("fungible hive biomass consumption bypasses its inactive nest-local allocation");
        }
        activeTask(state, job); return state.consumeFungibleHiveGrowthBiomass(job.id());
    }

    public static FrontierWorldState reduceCompleted(FrontierWorldState state, SubjectId subject, HiveGrowthCompleted completed) {
        HiveGrowthJob job = state.hiveColony().growthJobs().get(completed.jobId());
        if (job == null || !subject.equals(job.hiveId()) || !job.bioform().id().equals(completed.birth().actorId()))
            throw new IllegalArgumentException("hive growth completion lacks its owning hive or exact newborn");
        activeTask(state, job); return state.completeHiveGrowth(completed.jobId());
    }

    public static FrontierWorldState reduceBlocked(FrontierWorldState state, SubjectId subject, HiveGrowthBlocked blocked) {
        if (!subject.equals(blocked.hiveId()) || !blocked.hiveId().equals(state.bootstrap().hive().id())) throw new IllegalArgumentException("hive growth block lacks its owning colony");
        HiveGrowthJob job = state.hiveColony().growthJobs().get(blocked.workId());
        if (job == null) return state;
        if (!job.hiveId().equals(blocked.hiveId()) || !job.nestId().equals(blocked.nestId())) throw new IllegalArgumentException("hive growth block names a foreign active job");
        return state.cancelHiveGrowth(job.id());
    }

    public static FrontierWorldState reducePrepared(FrontierWorldState state, SubjectId subject, PhysicalIntent intent) {
        if (intent.kind() != PhysicalIntentKind.EXACT_ITEM_CONSUMPTION) throw new IllegalArgumentException("hive growth has invalid physical intent kind");
        HiveGrowthJob job = state.hiveColony().growthJobs().get(intent.causeSubjectId());
        if (job == null || !subject.equals(job.hiveId()) || !intent.id().equals(job.consumptionIntentId())
                || !intent.roles().equals(PhysicalIntentRoleBinding.hiveGrowthConsumption(job.id(), job.consumedItemId()))) throw new IllegalArgumentException("hive growth consumption intent does not bind its active job");
        if (job.inputHold() instanceof HiveGrowthInputHold.FungibleCold held) {
            CustodyAccount account = state.inventory().fungibleResources().accounts().get(held.accountId());
            boolean bound = account != null && state.inventory().fungibleResources().bindings().values().stream().anyMatch(binding -> binding.accountId().equals(account.id()));
            if (!bound || !ReferenceContainerCustody.hasLiveCustody(state, ((ResourceCustody.Container) account.custody()).containerId())) {
                throw new IllegalArgumentException("fungible hive growth physical consumption requires current local store custody");
            }
            return state.preparePhysicalIntent(intent);
        }
        ExactItemStack input = state.inventory().items().get(job.consumedItemId());
        if (input == null || !BIOMASS.equals(input.itemKind()) || input.count() != 64 || !(input.custody() instanceof InventoryCustody.ContainerSlot slot)
                || !state.isHiveStore(slot.containerId())) throw new IllegalArgumentException("hive growth consumption requires an exact biomass stack");
        if (!ReferenceContainerCustody.hasLiveCustody(state, slot.containerId())) {
            throw new IllegalArgumentException("hive growth physical consumption requires current local store custody");
        }
        if (ReferenceContainerCustody.blocksCanonicalUse(state, slot.containerId())) throw new IllegalArgumentException("hive growth physical consumption cannot use conflicted store evidence");
        if (!HiveStorageSupport.operationalNestForStore(state, slot.containerId()).id().equals(job.nestId())) {
            throw new IllegalArgumentException("hive growth consumption intent crosses nest-local biomass custody");
        }
        return state.preparePhysicalIntent(intent);
    }

    public static List<ProposedEvent> planTransition(FrontierWorldState state, PhysicalIntent intent, PhysicalIntentTransition transition, long now) {
        HiveGrowthJob job = state.hiveColony().growthJobs().get(intent.causeSubjectId());
        if (job == null || !intent.id().equals(job.consumptionIntentId())) throw new IllegalArgumentException("hive growth consumption has no active job");
        StrategicTask task = activeTask(state, job); ProposedEvent physical = new ProposedEvent(job.hiveId(), transition);
        if (transition.status() == PhysicalIntentStatus.CONFIRMED) return List.of(physical, schedule(complete(job, now + 200L)));
        if (transition.status() == PhysicalIntentStatus.UNKNOWN_AFTER_RESTART) return List.of(physical,
                new ProposedEvent(job.hiveId(), HiveGrowthDiagnosticProducer.PHYSICAL_CONSUMPTION_UNKNOWN.create(job.hiveId(), job.nestId(), job.id())),
                transition(task, StrategicTaskStatus.BLOCKED));
        return List.of(physical);
    }

    private static StrategicTask task(FrontierWorldState state, SubjectId id, StrategicTaskStatus status) {
        StrategicTask task = state.strategicPlans().tasks().get(id);
        if (task == null || task.kind() != StrategicTaskKind.GROW_HIVE_ORGANISM || task.status() != status) {
            throw new IllegalStateException("hive growth schedule has no matching strategic task");
        }
        return task;
    }

    private static StrategicTask activeTask(FrontierWorldState state, HiveGrowthJob job) {
        StrategicTask task = task(state, job.taskId(), StrategicTaskStatus.ACTIVE);
        if (!task.ownerId().equals(job.hiveId()))
            throw new IllegalArgumentException("hive growth job declares a foreign strategic task owner");
        return task;
    }

    private static ProposedEvent transition(StrategicTask task, StrategicTaskStatus status) { return new ProposedEvent(task.ownerId(), new StrategicTaskTransition(task.id(), status)); }
    private static HiveNest targetNest(FrontierWorldState state, int ordinal) {
        List<HiveNest> nests = state.bootstrap().hive().seedNests();
        if (ordinal < 1 || nests.isEmpty()) throw new IllegalStateException("hive growth ordinal has no seed nest");
        return nests.get(Math.floorMod(ordinal, nests.size()));
    }
    private static SubjectId storeForNest(FrontierWorldState state, HiveNest nest) {
        return java.util.stream.Stream.concat(state.bootstrap().hive().organs().stream(), state.hiveColony().addedOrgans().values().stream())
                .filter(organ -> organ.nestId().equals(nest.id()) && organ.kind() == HiveOrganKind.STORE && state.isHiveOrganOperational(organ.id()))
                .findFirst().flatMap(HiveOrgan::containerId).orElseThrow(() -> new IllegalArgumentException("growth target nest has no operational exact store"));
    }
    private static ScheduledAction complete(HiveGrowthJob job, long due) {
        return new ScheduledAction(new ScheduleId("schedule:hive-growth-task-complete-" + job.id().value().substring("job:".length())), new SimInstant(due), 0,
                job.id(), "frontier.hive.growth.task.complete", 1);
    }
    private static ProposedEvent schedule(ScheduledAction action) { return new ProposedEvent(action.subject(), new ScheduleEffect.Created(action)); }
    private static HiveGrowthJob growthJob(StrategicTask task, SubjectId hive, HiveNest nest, ExactItemStack input, int ordinal) {
        int column = (ordinal - 1) % 8; int row = (ordinal - 1) / 8; int x = nest.anchor().x() + 12 + column * 8; int z = nest.anchor().z() + 12 + row * 8;
        SubjectId jobId = new SubjectId("job:hive-growth-" + ordinal);
        String nestSuffix = nest.id().value().substring("nest:seed-".length());
        return new HiveGrowthJob(jobId, task.id(), hive, nest.id(), input.id(), new PhysicalIntentId("intent:hive-growth-biomass-" + ordinal),
                new HiveOrgan(new SubjectId("organ:" + nestSuffix + "-grown-relay-" + ordinal), hive, nest.id(), HiveOrganKind.RELAY, new BlockPosition(x, nest.anchor().y(), z), Optional.empty()),
                new Bioform(new SubjectId("bioform:" + nestSuffix + "-grown-" + ordinal), hive, nest.id(), BioformChassis.RUNT,
                        java.util.Set.of(BioformMutation.ARMORED), BioformAssignment.DEFEND, new BlockPosition(x + 4, nest.anchor().y(), z)));
    }
    private static HiveGrowthJob growthJob(StrategicTask task, SubjectId hive, HiveNest nest, FungibleResourceCustodySupport.LotAtContainer input, int ordinal) {
        int column = (ordinal - 1) % 8; int row = (ordinal - 1) / 8; int x = nest.anchor().x() + 12 + column * 8; int z = nest.anchor().z() + 12 + row * 8;
        SubjectId jobId = new SubjectId("job:hive-growth-" + ordinal); String nestSuffix = nest.id().value().substring("nest:seed-".length());
        return new HiveGrowthJob(jobId, task.id(), hive, nest.id(), input.lot().id(), new HiveGrowthInputHold.FungibleCold(input.lot().id(), input.accountId(),
                new SubjectId("claim:hive-growth-" + ordinal)), new PhysicalIntentId("intent:hive-growth-biomass-" + ordinal),
                new HiveOrgan(new SubjectId("organ:" + nestSuffix + "-grown-relay-" + ordinal), hive, nest.id(), HiveOrganKind.RELAY,
                        new BlockPosition(x, nest.anchor().y(), z), Optional.empty()),
                new Bioform(new SubjectId("bioform:" + nestSuffix + "-grown-" + ordinal), hive, nest.id(), BioformChassis.RUNT,
                        java.util.Set.of(BioformMutation.ARMORED), BioformAssignment.DEFEND, new BlockPosition(x + 4, nest.anchor().y(), z)));
    }
}
