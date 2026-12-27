package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtractionBatch;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.*;

/** One admitted tree and worker. Item custody, cargo and motion remain with
 * their shared owners. A completed child stays here through resource adoption. */
public record ForestryJob(ResidentAuthorityChange.Acquire admission, Phase phase,
        ExactEquipmentChange.Reserve toolClaim, ShipmentEndpoint toolReturn, InventoryCustody.ContainerSlot returnSlot,
        Optional<ExactEquipmentChange> toolRequest, Optional<Work> work, Optional<ResourceStockChange> stock,
        Optional<ActorContainerItemOrder> delivery, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release,
        long movementRevision, long changedAt, Optional<SourceProductionRequest.Use> sourceUse, Optional<Planting> planting) {
    /** Saplings carried from home to one grove plot and set from its middle in one visit. */
    public record Planting(List<TreeId> trees, SurfaceAnchor station, WorkProgress progress, long growthTicks) {
        public Planting {
            trees = List.copyOf(trees); Objects.requireNonNull(station); Objects.requireNonNull(progress);
            if (trees.isEmpty() || trees.size() > 16 || Set.copyOf(trees).size() != trees.size() || growthTicks < 1) throw new IllegalArgumentException("invalid grove planting");
        }
        public Planting labour(WorkProgress next) { return new Planting(trees, station, next, growthTicks); }
        /** Every place still waits for its sapling. */
        public boolean current(ForestryOwnerState state) {
            return trees.stream().allMatch(tree -> state.sources().containsKey(tree) && GrovePlanting.vacant(state.sources().get(tree)));
        }
    }
    public ForestryJob(ResidentAuthorityChange.Acquire admission, Phase phase,
            ExactEquipmentChange.Reserve toolClaim, ShipmentEndpoint toolReturn, InventoryCustody.ContainerSlot returnSlot,
            Optional<ExactEquipmentChange> toolRequest, Optional<Work> work, Optional<ResourceStockChange> stock,
            Optional<ActorContainerItemOrder> delivery, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release,
            long movementRevision, long changedAt, Optional<SourceProductionRequest.Use> sourceUse) {
        this(admission, phase, toolClaim, toolReturn, returnSlot, toolRequest, work, stock, delivery, returnTo, release, movementRevision, changedAt, sourceUse, Optional.empty());
    }
    public ForestryJob(ResidentAuthorityChange.Acquire admission, Phase phase,
            ExactEquipmentChange.Reserve toolClaim, ShipmentEndpoint toolReturn, InventoryCustody.ContainerSlot returnSlot,
            Optional<ExactEquipmentChange> toolRequest, Optional<Work> work, Optional<ResourceStockChange> stock,
            Optional<ActorContainerItemOrder> delivery, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release,
            long movementRevision, long changedAt) {
        this(admission, phase, toolClaim, toolReturn, returnSlot, toolRequest, work, stock, delivery, returnTo, release, movementRevision, changedAt, Optional.empty());
    }
    public ForestryJob withSourceUse(SourceProductionRequest.Use use) {
        return new ForestryJob(admission, phase, toolClaim, toolReturn, returnSlot, toolRequest, work, stock, delivery, returnTo, release,
                movementRevision, changedAt, Optional.of(use), planting);
    }
    public enum Phase {
        ADMITTING(1), RESERVING_TOOL(2), TO_TOOL(3), TAKE_TOOL(4), TO_TREE(5), WORK(6), EFFECT(7), ACKNOWLEDGE(8),
        TO_STORE(9), DEPOSIT(10), TO_RETURN_TOOL(11), RETURN_TOOL(12), RELEASE_TOOL(13), CLEARING(14), RELEASING(15), DRAIN(16), TO_GROVE(17), PLANT(18);
        private final int tag;
        Phase(int tag) { this.tag = tag; }
        public int wireTag() { return tag; }
        public boolean planting() { return this == TO_GROVE || this == PLANT; }
        public static Phase require(int tag) {
            return switch (tag) {
                case 1 -> ADMITTING; case 2 -> RESERVING_TOOL; case 3 -> TO_TOOL; case 4 -> TAKE_TOOL; case 5 -> TO_TREE; case 6 -> WORK;
                case 7 -> EFFECT; case 8 -> ACKNOWLEDGE; case 9 -> TO_STORE; case 10 -> DEPOSIT; case 11 -> TO_RETURN_TOOL;
                case 12 -> RETURN_TOOL; case 13 -> RELEASE_TOOL; case 14 -> CLEARING; case 15 -> RELEASING; case 16 -> DRAIN; case 17 -> TO_GROVE; case 18 -> PLANT;
                default -> throw new IllegalArgumentException("unknown forestry job phase");
            };
        }
    }
    public record Cargo(ResourceLot part, SubjectId account, ActorItemSlot.Pocket slot) {
        public Cargo { Objects.requireNonNull(part); Objects.requireNonNull(account); Objects.requireNonNull(slot); }
    }
    public record Execution(UUID intent, ResidentAuthorityState.Grant worker, Optional<ActorActuationId> hot, Optional<OwnedWorkEffect.ColdResult> cold,
            long sourceGeneration, ToolUse tool, ResourceStockChange.Borrow access, Optional<Cargo> cargo,
            BlockExtraction extraction) {
        public Execution {
            Objects.requireNonNull(intent); Objects.requireNonNull(worker); Objects.requireNonNull(hot); Objects.requireNonNull(cold); Objects.requireNonNull(tool);
            Objects.requireNonNull(access); Objects.requireNonNull(cargo); Objects.requireNonNull(extraction);
            if (hot.isPresent() == cold.isPresent() || sourceGeneration < 0 || cold.isPresent() && sourceGeneration < 1
                    || worker.controller().kind() != CanonicalOwnerId.Kind.FORESTRY || worker.execution().activityKind() != ActorActivityKind.FORESTRY
                    || !access.activity().equals(worker) || !access.client().equals(worker.controller()) || !extraction.execution().equals(worker.execution())
                    || !tool.before().custody().equals(new InventoryCustody.Actor(worker.execution().actorId()))
                    || hot.filter(value -> !value.execution().equals(worker.execution())).isPresent()
                    || cold.filter(value -> !value.actor().body().owner().subject().equals(worker.execution().actorId())
                        || !value.actor().body().owner().world().equals(worker.controller().world())).isPresent()
                    || cargo.isPresent() == extraction.output().isEmpty() || extraction.output().size() > 1
                    || cargo.map(Cargo::part).filter(part -> !part.economicOwnerId().equals(worker.controller().subject())
                        || !part.itemKind().equals(extraction.output().getFirst().itemKind()) || part.quantity() > 64 || !part.lineage().isEmpty()).isPresent())
                throw new IllegalArgumentException("forestry child lost its exact source, worker, tool or cargo plan");
        }
    }
    public record Completion(OwnedWorkEffect effect, ExactEquipmentChange.WorkUsed tool, Optional<ResourceExtractionAccrued> output) {
        public Completion {
            Objects.requireNonNull(effect); Objects.requireNonNull(tool); Objects.requireNonNull(output);
            if (!tool.effect().equals(effect) || output.filter(value -> !value.effect().equals(effect)).isPresent()) throw new IllegalArgumentException("forestry child mixed different resource effects");
        }
        public OwnerWorkResultDependency result() { return new OwnerWorkResultDependency(effect, Optional.of(tool), output); }
    }
    public record Work(TreeFelling felling, int applied, WorkProgress progress, Optional<Execution> execution, Optional<Completion> completed) {
        public Work {
            Objects.requireNonNull(felling); Objects.requireNonNull(progress); Objects.requireNonNull(execution); Objects.requireNonNull(completed);
            if (applied < 0 || applied >= felling.batch().effects().size() || execution.isPresent() && !progress.complete() || completed.isPresent() && execution.isEmpty())
                throw new IllegalArgumentException("forestry work lost its paid exact child prefix");
            execution.ifPresent(value -> {
                var child = felling.batch().effects().get(applied); var actual = value.extraction();
                if (!value.worker().execution().equals(felling.batch().execution()) || !actual.operationId().equals(child.operationId())
                        || !actual.execution().equals(child.execution()) || !actual.target().equals(child.target()) || !actual.definition().equals(child.definition()))
                    throw new IllegalArgumentException("forestry execution replaced its declared child");
            });
            completed.ifPresent(value -> {
                var prepared = execution.orElseThrow();
                if (!value.effect().intent().equals(prepared.intent()) || !value.effect().activity().equals(prepared.worker())
                        || !value.effect().hotActor().equals(prepared.hot()) || !value.effect().coldResult().equals(prepared.cold())
                        || !value.tool().use().equals(prepared.tool()) || value.output().isPresent() != prepared.cargo().isPresent()
                        || value.output().filter(output -> !output.access().equals(prepared.access())
                            || !output.part().equals(prepared.cargo().orElseThrow().part()) || !output.account().equals(prepared.cargo().orElseThrow().account())
                            || !output.slot().equals(prepared.cargo().orElseThrow().slot())
                            || !output.output().equals(prepared.extraction().output().getFirst())).isPresent())
                    throw new IllegalArgumentException("forestry completion replaced its retained resource plan");
            });
        }
        public Work labour(WorkProgress next) { return new Work(felling, applied, next, execution, completed); }
        public Work prepare(Execution next) { return new Work(felling, applied, progress, Optional.of(next), Optional.empty()); }
        public Work finish(Completion next) { return new Work(felling, applied, progress, execution, Optional.of(next)); }
        public Optional<Work> advance() {
            return applied + 1 == felling.batch().effects().size() ? Optional.empty()
                    : Optional.of(new Work(felling, applied + 1, progress, Optional.empty(), Optional.empty()));
        }
    }
    public ForestryJob {
        Objects.requireNonNull(admission); Objects.requireNonNull(phase); Objects.requireNonNull(toolClaim); Objects.requireNonNull(toolReturn); Objects.requireNonNull(returnSlot);
        Objects.requireNonNull(toolRequest); Objects.requireNonNull(work); Objects.requireNonNull(stock); Objects.requireNonNull(delivery); Objects.requireNonNull(returnTo); Objects.requireNonNull(release);
        Objects.requireNonNull(sourceUse); Objects.requireNonNull(planting);
        if (planting.isPresent() != phase.planting() || planting.isPresent() && (work.isPresent() || stock.isPresent() || delivery.isPresent() || toolRequest.isPresent()))
            throw new IllegalArgumentException("planting needs free hands and its own phase");
        var controller = admission.operation().producer(); var execution = admission.successor();
        if (sourceUse.filter(use -> !use.producer().equals(controller)).isPresent()) throw new IllegalArgumentException("foreign source production request");
        if (controller.kind() != CanonicalOwnerId.Kind.FORESTRY || execution.activityKind() != ActorActivityKind.FORESTRY || movementRevision < 1 || changedAt < 0
                || !toolClaim.operation().producer().equals(controller) || !ExactEquipmentState.borrowerMatches(toolClaim, execution)
                || !toolReturn.settlementId().equals(controller.subject()) || !returnSlot.containerId().equals(toolReturn.containerId())
                || toolRequest.filter(value -> !value.target().equals(toolClaim.target()) || !value.operation().producer().equals(controller)).isPresent()
                || work.filter(value -> !value.felling().batch().execution().equals(execution)).isPresent()
                || stock.filter(value -> !access(value).client().equals(controller) || !access(value).activity().execution().equals(execution)).isPresent()
                || delivery.filter(value -> !value.ownerId().equals(execution.activityOwnerId()) || !value.actorId().equals(execution.actorId())
                    || value.direction() != ActorContainerItemOrder.Direction.PLACE).isPresent()
                || release.isPresent() != (phase == Phase.RELEASING) || release.filter(value -> !value.execution().equals(execution)).isPresent()
                || (phase == Phase.TO_TREE || phase == Phase.WORK || phase == Phase.EFFECT || phase == Phase.ACKNOWLEDGE) && work.isEmpty()
                || phase == Phase.EFFECT && work.orElseThrow().execution().isEmpty() || phase == Phase.ACKNOWLEDGE && work.orElseThrow().completed().isEmpty()
                || (phase == Phase.TO_STORE || phase == Phase.DEPOSIT) && delivery.isEmpty())
            throw new IllegalArgumentException("forestry continuation lost its nominal worker, tree, item or phase");
    }
    public static ResourceStockChange.Borrow access(ResourceStockChange request) {
        return switch (request) {
            case ResourceStockChange.Borrow value -> value;
            case ResourceStockChange.Transfer value -> value.access();
            case ResourceStockColdChange.Transfer value -> value.access();
            case ResourceStockChange.Release value -> value.access();
            default -> throw new IllegalArgumentException("forestry continuation has another stock request");
        };
    }
    public Optional<ResidentAuthorityState.Grant> activeGrant(ResidentAuthorityState authority) {
        return authority.owner().equals(admission.target()) ? authority.current().filter(value -> value.controller().equals(admission.operation().producer())
                && value.execution().activityOwnerId().equals(id()) && value.execution().activityKind() == ActorActivityKind.FORESTRY && authority.permitsActuation(value.execution())) : Optional.empty();
    }
    public SubjectId actor() { return admission.target().subject(); }
    public SubjectId id() { return admission.successor().activityOwnerId(); }
    public SubjectId cargoAccount() { return new SubjectId(id().value() + "-timber"); }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder> movementOrder() {
        return goal().map(point -> new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(id(), actor(), phase().wireTag(),
                movementRevision(), List.of(point), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION));
    }
    public Optional<SurfaceAnchor> goal() {
        return switch (phase) {
            case TO_TOOL, TAKE_TOOL -> Optional.of(toolClaim.source().station());
            case TO_TREE, WORK -> work.map(value -> value.felling().batch().workStation());
            case TO_STORE, DEPOSIT -> delivery.map(ActorContainerItemOrder::station);
            case TO_RETURN_TOOL, RETURN_TOOL -> Optional.of(toolReturn.station());
            case TO_GROVE, PLANT -> planting.map(Planting::station);
            default -> Optional.empty();
        };
    }
    public ForestryJob transition(Phase next, Optional<ExactEquipmentChange> tool, Optional<Work> labour, Optional<ResourceStockChange> resources,
            Optional<ActorContainerItemOrder> deposit, Optional<ResidentAuthorityChange.Release> released, long tick) {
        return new ForestryJob(admission, next, toolClaim, toolReturn, returnSlot, tool, labour, resources, deposit, returnTo, released,
                next == phase ? movementRevision : Math.incrementExact(movementRevision), tick, sourceUse);
    }
    public ForestryJob plant(Phase next, Planting saplings, long tick) {
        return new ForestryJob(admission, next, toolClaim, toolReturn, returnSlot, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), returnTo,
                Optional.empty(), next == phase ? movementRevision : Math.incrementExact(movementRevision), tick, sourceUse, Optional.of(saplings));
    }
    /** Leaving the plot with the labour done sets the saplings; leaving earlier sets none. */
    public ForestryJob phase(Phase next, long tick) { return transition(next, toolRequest, work, stock, delivery, release, tick); }
    public ForestryJob reapproach(SurfaceAnchor station, long tick) {
        var previous = work.orElseThrow();
        if (previous.execution().isPresent() || previous.progress().running())
            throw new IllegalArgumentException("active cutting must settle before changing its approach");
        var felling = previous.felling();
        var batch = felling.batch();
        var target = new TreeFelling(felling.tree(), felling.sourceRevision(),
                new BlockExtractionBatch(batch.operationId(), batch.execution(), station, batch.contact(), batch.effects()));
        var retained = new Work(target, previous.applied(), previous.progress(), Optional.empty(), Optional.empty());
        return new ForestryJob(admission, phase, toolClaim, toolReturn, returnSlot, toolRequest, Optional.of(retained),
                stock, delivery, returnTo, release, Math.incrementExact(movementRevision), tick, sourceUse);
    }
    public ForestryJob returning(ShipmentEndpoint destination, long tick) {
        if ((phase != Phase.TO_RETURN_TOOL && phase != Phase.RETURN_TOOL) || toolRequest.isPresent() || stock.isPresent())
            throw new IllegalArgumentException("submitted tool return cannot be redirected");
        return new ForestryJob(admission, Phase.TO_RETURN_TOOL, toolClaim, destination, new InventoryCustody.ContainerSlot(destination.containerId(), 0),
                Optional.empty(), work, stock, delivery, returnTo, release, Math.incrementExact(movementRevision), tick, sourceUse);
    }

}
