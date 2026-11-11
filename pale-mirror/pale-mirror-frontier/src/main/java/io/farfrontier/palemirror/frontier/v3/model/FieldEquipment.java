package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.tooling.*;
import java.util.*;

/** Agriculture declares the operation's tool requirement; shared equipment owns eligibility and transfers. */
public final class FieldEquipment {
    private static final ImmutableInputView<java.util.Set<io.farfrontier.palemirror.frontier.v3.api.SubjectId>> PENDING_CONTAINERS = new ImmutableInputView<>();
    public static EquipmentRequirements requirements(FrontierWorldState state) {
        return new EquipmentRequirements(state.bootstrap().ruleset().fields().crops().stream()
                .flatMap(policy -> requirements(policy.kind()).alternatives().stream()).distinct().toList());
    }
    public static EquipmentRequirements requirements(ResourceSiteKind kind) {
        var requirements = new HashSet<ToolRequirement>(); requirements.add(kind.crop().harvestTool());
        ResourceFieldCycle.Soil.catalog().soils().stream().filter(ResourceFieldCycle.Soil::untilled)
                .map(soil -> ResourceFieldCycle.Soil.catalog().step(soil).tool()).forEach(requirements::add);
        return EquipmentRequirements.allOf(requirements);
    }
    public static Optional<io.farfrontier.palemirror.frontier.v3.api.SubjectId> pendingOwnerForActor(
            FrontierWorldState state, io.farfrontier.palemirror.frontier.v3.api.SubjectId actor) {
        var authority = state.actorExecutions().actors().get(actor);
        if (authority == null) return Optional.empty();
        var execution = authority.current().filter(id -> id.activityKind() == io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FIELD_HARVEST)
                .or(() -> authority.continuations().stream().filter(id -> id.activityKind() == io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FIELD_HARVEST).findFirst());
        return execution.flatMap(id -> state.resourceSites().harvestJob(id.activityOwnerId())
                .filter(job -> job.workerId().equals(actor) && job.equipment().pending().isPresent())
                .map(ResourceSiteHarvestJob::id));
    }
    public static boolean pendingForContainer(FrontierWorldState state, io.farfrontier.palemirror.frontier.v3.api.SubjectId container) {
        return PENDING_CONTAINERS.get(List.of(state.resourceSites().sites()), () -> {
            var containers = new HashSet<io.farfrontier.palemirror.frontier.v3.api.SubjectId>();
            state.resourceSites().sites().values().forEach(site -> site.harvestJobs().values().forEach(job ->
                    job.equipment().pending().ifPresent(step -> containers.add(step.slot().containerId()))));
            return Set.copyOf(containers);
        }).contains(container);
    }
    public static boolean transferAvailable(FrontierWorldState state, ResourceSiteHarvestJob job) {
        var endpoint = endpoint(state, job);
        var item = state.inventory().items().get(job.equipment().itemId());
        var container = state.inventory().containers().get(endpoint.containerId());
        if (item == null || container == null || ReferenceContainerCustody.blocksCanonicalUse(state, container.id())
                || ContainerPhysicalAuthorityComposition.pending(state, container.id())) return false;
        return job.equipment().stage() == WorkToolAssignment.Stage.ACQUIRING
                ? WorkEquipmentStorage.sourceAvailable(state, item, container.id())
                    && requirements(state.resourceSite(job.siteId()).kind()).serviceable(state.bootstrap().ruleset().tools(), item)
                : WorkEquipmentStorage.available(state, item, endpoint);
    }
    public static Optional<ToolRequirement> requirement(ResourceSiteKind kind, ResourceFieldCycle cycle, ResourceFieldLayout.CellId cell) {
        return switch (cycle.expectedWorkOutcome(cell)) {
            case HARVESTED -> Optional.of(kind.crop().harvestTool());
            case TILLED -> Optional.of(ResourceFieldCycle.Soil.catalog().step(cycle.cell(cell).soil()).tool());
            default -> Optional.empty();
        };
    }
    public static ExactItemStack held(FrontierWorldState state, ResourceSiteHarvestJob job) {
        var item = state.inventory().items().get(job.equipment().itemId());
        if (item == null || job.equipment().stage() != WorkToolAssignment.Stage.EQUIPPED
                || !item.custody().equals(new InventoryCustody.Actor(job.workerId())))
            throw new IllegalArgumentException("field work lacks its exact equipped tool");
        return item;
    }
    /** Check the CURRENT selected operation; growth, skips and retargeting may change its requirement after the previous receipt. */
    public static boolean needsService(FrontierWorldState state, ResourceSiteHarvestJob job) {
        if (job.progress().complete() || job.returningForBatch() || job.hasPendingPhysicalWork()
                || job.equipment().stage() != WorkToolAssignment.Stage.EQUIPPED) return false;
        return requirement(state.resourceSite(job.siteId()).kind(), state.resourceSites().cycle(job.siteId()), job.target().cellId())
                .filter(required -> !state.bootstrap().ruleset().tools().serviceable(held(state, job), required)).isPresent();
    }
    public static Optional<ToolUse> use(FrontierWorldState state, ResourceSiteHarvestJob job, ResourceFieldCycle.WorkOutcome outcome) {
        var cycle = state.resourceSites().cycle(job.siteId()); var cell = job.target().cellId();
        if (cycle.expectedWorkOutcome(cell) != outcome) throw new IllegalArgumentException("tool use has a foreign field operation");
        return requirement(state.resourceSite(job.siteId()).kind(), cycle, cell).map(required -> ToolUse.prepare(held(state, job), state.bootstrap().ruleset().tools(), required));
    }
    public static boolean transferring(ResourceSiteHarvestJob job) {
        return job.equipment().stage() == WorkToolAssignment.Stage.ACQUIRING
                || job.progress().complete() && job.undeliveredYieldQuantity() == 0 && job.equipment().stage() == WorkToolAssignment.Stage.EQUIPPED
                    && job.equipment().returnTarget().isPresent();
    }
    public static boolean needsReturnStorage(FrontierWorldState state, ResourceSiteHarvestJob job) {
        return job.progress().complete() && job.undeliveredYieldQuantity() == 0 && job.equipment().stage() == WorkToolAssignment.Stage.EQUIPPED
                && job.equipment().pending().isEmpty()
                && job.equipment().returnTarget().filter(target -> WorkEquipmentStorage.available(state, held(state, job), target)).isEmpty();
    }
    /** Eligibility reads stock/capacity only; choosing a reachable endpoint belongs to the work planner. */
    public static boolean waitingForStorage(FrontierWorldState state, ResourceSiteHarvestJob job) {
        if (transferring(job)) return !transferAvailable(state, job);
        return needsReturnStorage(state, job) && ResourceStorageSelection.candidates(state,
                held(state, job).economicOwnerId(), held(state, job).itemKind(),
                state.actorLocations().get(job.workerId()).supportingSurface(), Set.of(ResourceStorageRole.WAREHOUSE))
                .stream().noneMatch(endpoint -> WorkEquipmentStorage.available(state, held(state, job), endpoint));
    }
    public static Optional<FieldEquipmentChanged> selectReturn(FrontierWorldState state, ResourceSiteHarvestJob job) {
        if (!needsReturnStorage(state, job) || job.progress().hasPendingPhysicalWork()) return Optional.empty();
        return WorkEquipmentStorage.select(state, held(state, job), state.actorLocations().get(job.workerId()).supportingSurface(), state.actorLocations().get(job.workerId()).navigationProfile())
                .map(target -> new FieldEquipmentChanged(job.siteId(), job.id(), job.equipment().stage(),
                        FieldEquipmentChanged.Action.SELECT_RETURN, Optional.empty(), Optional.of(target)));
    }
    /** Detached endpoint selection is advice about one exact worker/tool/job basis. */
    public record ReturnBasis(ResourceSiteHarvestJob job,
            io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId actuation,
            BodyPosition origin, ExactItemStack item) {
        public static ReturnBasis capture(FrontierWorldState state, ResourceSiteHarvestJob job) {
            var execution = state.actorExecutions().current(
                    io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind.FIELD_HARVEST).get(job.workerId());
            return new ReturnBasis(job, new io.farfrontier.palemirror.frontier.v3.model.execution.ActorActuationId(
                    ActorBodyAuthority.current(state, job.workerId()), execution),
                    state.actorLocations().get(job.workerId()).body(), held(state, job));
        }
        public boolean current(FrontierWorldState state) {
            var location = state.actorLocations().get(job.workerId());
            return state.resourceSites().harvestJob(job.id()).filter(job::equals).isPresent()
                    && location != null && location.condition().status() == ActorLifeStatus.ALIVE && location.body().equals(origin)
                    && item.equals(state.inventory().items().get(item.id()))
                    && actuation.execution().equals(state.actorExecutions().current(actuation.execution().activityKind()).get(job.workerId()))
                    && state.fencedRecovery().current().containsKey(
                            io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.recoveryBindingId(job.workerId()))
                    && ActorBodyAuthority.current(state, job.workerId()).equals(actuation.body());
        }
    }
    public static ShipmentEndpoint endpoint(FrontierWorldState state, ResourceSiteHarvestJob job) {
        return job.equipment().stage() == WorkToolAssignment.Stage.ACQUIRING ? job.equipment().source()
                : job.equipment().returnTarget().orElseThrow(() -> new IllegalArgumentException("equipment return has no selected destination"));
    }
    public static ActorContainerItemOrder order(FrontierWorldState state, ResourceSiteHarvestJob job,
                                                Optional<InventoryCustody.ContainerSlot> retainedSlot) {
        if (!transferring(job)) throw new IllegalArgumentException("field equipment has no current service operation");
        return WorkEquipmentOrders.create(state, job.id(), job.workerId(), state.inventory().items().get(job.equipment().itemId()),
                endpoint(state, job), job.equipment().stage() == WorkToolAssignment.Stage.ACQUIRING
                        ? ActorContainerItemOrder.Direction.TAKE : ActorContainerItemOrder.Direction.PLACE,
                retainedSlot, job.equipment().stage().wireTag(), job.storageRevision());
    }
    private FieldEquipment() { }
}
