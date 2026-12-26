package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.DecisionIdentifiers;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import java.util.*;

/** One farmer's retained continuation. Cell labour, resource delivery and native
 * acknowledgement belong to this job; navigation and resource state do not. */
public record CultivationJob(ResidentAuthorityChange.Acquire admission, SubjectId site, Phase phase,
        Optional<Equipment> equipment, Optional<ExactEquipmentChange> toolRequest,
        Optional<CellWork> work, Optional<Stock> stock, Optional<ActorContainerItemOrder> delivery, SurfaceAnchor returnTo,
        Optional<ResidentAuthorityChange.Release> release, long changedAt) {
    public CultivationJob(ResidentAuthorityChange.Acquire admission, SubjectId site, Phase phase,
            ExactEquipmentChange.Reserve toolClaim, ToolReturn toolReturn, Optional<ExactEquipmentChange> toolRequest,
            Optional<CellWork> work, Optional<Stock> stock, Optional<ActorContainerItemOrder> delivery, SurfaceAnchor returnTo,
            Optional<ResidentAuthorityChange.Release> release, long changedAt) {
        this(admission, site, phase, Optional.of(new Equipment(toolClaim, toolReturn)), toolRequest, work, stock, delivery, returnTo, release, changedAt);
    }
    public record Equipment(ExactEquipmentChange.Reserve claim, ToolReturn returning) {
        public Equipment { Objects.requireNonNull(claim); Objects.requireNonNull(returning); }
    }
    public ExactEquipmentChange.Reserve toolClaim() { return equipment.orElseThrow().claim(); }
    public ToolReturn toolReturn() { return equipment.orElseThrow().returning(); }
    public enum Phase {
        ADMITTING(1), RESERVING_TOOL(2), TO_TOOL(3), TAKE_TOOL(4), SELECT_CELL(5), TO_CELL(6), WORK(7), EFFECT(8), ACKNOWLEDGE(9),
        TO_STORE(10), DEPOSIT(11), TO_RETURN_TOOL(12), RETURN_TOOL(13), RELEASE_TOOL(14), CLEARING(15), RELEASING(16), SELECT_STORE(17);
        private final int tag;
        Phase(int tag) { this.tag = tag; }
        public int wireTag() { return tag; }
        public static Phase require(int tag) {
            return switch (tag) {
                case 1 -> ADMITTING; case 2 -> RESERVING_TOOL; case 3 -> TO_TOOL; case 4 -> TAKE_TOOL; case 5 -> SELECT_CELL; case 6 -> TO_CELL; case 7 -> WORK; case 8 -> EFFECT;
                case 9 -> ACKNOWLEDGE; case 10 -> TO_STORE; case 11 -> DEPOSIT; case 12 -> TO_RETURN_TOOL; case 13 -> RETURN_TOOL; case 14 -> RELEASE_TOOL; case 15 -> CLEARING; case 16 -> RELEASING; case 17 -> SELECT_STORE;
                default -> throw new IllegalArgumentException("unknown field work phase");
            };
        }
    }
    public record Source(SubjectId site,long layoutRevision,ResourceFieldLayout.ChunkColumn column,long savedGeneration,Access access) {
        public enum Access {
            DETACHED(1),NATIVE(2);
            private final int tag;Access(int tag){this.tag=tag;}public int wireTag(){return tag;}
            public static Access require(int tag){return switch(tag){case 1->DETACHED;case 2->NATIVE;default->throw new IllegalArgumentException("unknown field source access");};}
        }
        public Source { Objects.requireNonNull(site);Objects.requireNonNull(column);Objects.requireNonNull(access);if(layoutRevision<1 || savedGeneration<1)throw new IllegalArgumentException("field operation lost its source partition"); }
        public static Source at(SubjectId site,ResourceFieldCycle cycle,CultivationSurface surface,ResourceFieldLayout.CellId cell,Access access) {
            Objects.requireNonNull(surface);var column=ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(cell));var part=Objects.requireNonNull(surface.columns().get(column));
            return new Source(site,cycle.layout().revision(),column,part.generation(),access);
        }
        public boolean matches(CultivationSurface surface) {
            return surface!=null && surface.layoutRevision()>=layoutRevision && Optional.ofNullable(surface.columns().get(column)).filter(value->value.generation()==savedGeneration).isPresent();
        }
        public boolean available(CultivationSurface surface,ResourceFieldCycle cycle,ResourceFieldLayout.CellId cell) {
            return matches(surface) && column.equals(ResourceFieldPhysicalSurface.chunkOf(cycle.layout().requireCell(cell)))
                    && (access==Access.DETACHED?surface.permitsCold(cycle,cell):surface.permitsNative(cycle,cell));
        }
    }
    public record ToolReturn(ShipmentEndpoint endpoint, InventoryCustody.ContainerSlot slot) {
        public ToolReturn {
            Objects.requireNonNull(endpoint); Objects.requireNonNull(slot);
            if (!endpoint.containerId().equals(slot.containerId())) throw new IllegalArgumentException("tool return has another container slot");
        }
    }
    public record Tool(CanonicalOwnerId owner, OwnerOperationId reservation, ToolUse use) {
        public Tool {
            Objects.requireNonNull(owner); Objects.requireNonNull(reservation); Objects.requireNonNull(use);
            if (owner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !owner.subject().equals(use.before().id())
                    || reservation.kind() != OwnerOperationId.Kind.EQUIPMENT_RESERVE)
                throw new IllegalArgumentException("field work lost its exact tool use and retained loan");
        }
    }
    /** A complete output plan is checked against the stock owner's real ledger
     * before mutation. The stock loan lasts for this consequence, never labour. */
    public record Output(ResourceStockChange.Borrow access, ResourceLot part, SubjectId account, ActorItemSlot.Pocket slot,
            io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction extraction) {
        public Output {
            Objects.requireNonNull(access); Objects.requireNonNull(part); Objects.requireNonNull(account); Objects.requireNonNull(slot); Objects.requireNonNull(extraction);
            if (!FieldHarvestExtraction.isDefinition(extraction.definition()) || !extraction.execution().equals(access.activity().execution())
                    || !part.economicOwnerId().equals(access.target().subject()) || extraction.output().size() != 1 || !part.itemKind().equals(extraction.output().getFirst().itemKind())
                    || part.quantity() > 64 || !part.lineage().isEmpty()) throw new IllegalArgumentException("field output lost its exact actor, finite cargo or crop definition");
        }
    }
    /** Persisted before the common physical executor starts. A different current
     * body may cancel an unused intention; it cannot supply this one's effects. */
    public record Execution(ResidentAuthorityState.Grant worker,OwnedWorkEffect.ActorWitness actor,
            Optional<Tool> tool,Optional<Output> output,Source source) {
        public Execution {
            Objects.requireNonNull(worker);Objects.requireNonNull(actor);Objects.requireNonNull(tool);Objects.requireNonNull(output);Objects.requireNonNull(source);
            OwnedWorkEffect.requireActor(worker,actor);
            if(output.filter(value->!value.access().activity().equals(worker)).isPresent()
                    || tool.filter(value->!value.reservation().producer().equals(worker.controller())
                        || !value.use().before().custody().equals(new InventoryCustody.Actor(worker.execution().actorId()))).isPresent())
                throw new IllegalArgumentException("field operation lost its worker or exact resources");
        }
        public Optional<ActorActuationId> hot(){return actor instanceof OwnedWorkEffect.NativeActor value?Optional.of(value.actuation()):Optional.empty();}
        public Optional<OwnedWorkEffect.ColdResult> cold(){return actor instanceof OwnedWorkEffect.ColdResult value?Optional.of(value):Optional.empty();}
    }
    /** Completion is retained until both resource consumers and the field itself
     * have adopted it, then the existing native operation may acknowledge. */
    public record Completion(OwnedWorkEffect effect, Optional<ExactEquipmentChange.WorkUsed> tool, Optional<ResourceExtractionAccrued> output) {
        public Completion {
            Objects.requireNonNull(effect); Objects.requireNonNull(tool); Objects.requireNonNull(output);
            if (tool.filter(value -> !value.effect().equals(effect)).isPresent() || output.filter(value -> !value.effect().equals(effect)).isPresent())
                throw new IllegalArgumentException("field completion mixes different completed operations");
        }
        public OwnerWorkResultDependency result() { return new OwnerWorkResultDependency(effect, tool, output); }
    }
    public record CellWork(UUID intent, ResourceFieldWorkTarget target, ResourceFieldLayout.Cell cell, ResourceFieldCycle.CellState before,
            ResourceFieldCycle.WorkOutcome outcome, WorkProgress progress, Optional<Execution> execution, Optional<Completion> completed,
            Optional<SourceProductionRequest.Use> sourceUse, int expectedOutput) {
        public CellWork(UUID intent, ResourceFieldWorkTarget target, ResourceFieldLayout.Cell cell, ResourceFieldCycle.CellState before,
                ResourceFieldCycle.WorkOutcome outcome, WorkProgress progress, Optional<Execution> execution, Optional<Completion> completed) {
            this(intent, target, cell, before, outcome, progress, execution, completed, Optional.empty());
        }
        public CellWork(UUID intent, ResourceFieldWorkTarget target, ResourceFieldLayout.Cell cell, ResourceFieldCycle.CellState before,
                ResourceFieldCycle.WorkOutcome outcome, WorkProgress progress, Optional<Execution> execution, Optional<Completion> completed,
                Optional<SourceProductionRequest.Use> sourceUse) {
            this(intent, target, cell, before, outcome, progress, execution, completed, sourceUse,
                    execution.flatMap(Execution::output).map(value -> value.extraction().output().getFirst().quantity()).orElse(0));
        }
        public CellWork {
            Objects.requireNonNull(intent); Objects.requireNonNull(target); Objects.requireNonNull(cell); Objects.requireNonNull(before);
            Objects.requireNonNull(outcome); Objects.requireNonNull(progress); Objects.requireNonNull(execution); Objects.requireNonNull(completed);
            Objects.requireNonNull(sourceUse);
            if (expectedOutput < 0 || expectedOutput > 64 || sourceUse.isPresent() && expectedOutput == 0
                    || outcome != ResourceFieldCycle.WorkOutcome.HARVESTED && expectedOutput != 0)
                throw new IllegalArgumentException("crop work lost its whole-cell output reservation");
            if (sourceUse.filter(use -> outcome != ResourceFieldCycle.WorkOutcome.HARVESTED || use.producer().kind() != CanonicalOwnerId.Kind.CULTIVATION).isPresent())
                throw new IllegalArgumentException("crop request attached to another work kind");
            if (!target.cellId().equals(cell.id()) || outcome == ResourceFieldCycle.WorkOutcome.SKIPPED_BLOCKED || outcome == ResourceFieldCycle.WorkOutcome.SKIPPED_IMMATURE
                    || execution.isPresent() && !progress.complete() || completed.isPresent() && execution.isEmpty())
                throw new IllegalArgumentException("field operation lost its exact cell or completed labour");
            execution.ifPresent(value -> {
                if ((!value.source().site().equals(target.siteId()) || value.source().layoutRevision()<target.layoutRevision()
                        || !value.source().column().equals(ResourceFieldPhysicalSurface.chunkOf(cell)))
                        || value.tool().isPresent() != (outcome != ResourceFieldCycle.WorkOutcome.PLANTED)
                        || value.output().isPresent() != (outcome == ResourceFieldCycle.WorkOutcome.HARVESTED)
                        || value.output().filter(output -> !output.extraction().operationId().equals(intent.toString()) || !output.extraction().target().equals(cell.crop())).isPresent())
                    throw new IllegalArgumentException("field effect has a foreign tool/output contract");
            });
            completed.ifPresent(value -> {
                var prepared = execution.orElseThrow();
                if (!value.effect().intent().equals(intent) || !value.effect().activity().equals(prepared.worker())
                        || value.tool().isPresent() != prepared.tool().isPresent() || value.output().isPresent() != prepared.output().isPresent()
                        || !value.effect().actor().equals(prepared.actor())
                        || (prepared.source().access()==Source.Access.NATIVE)!=value.effect().nativeResult().isPresent()
                        || value.tool().filter(tool -> !tool.use().equals(prepared.tool().orElseThrow().use())
                            || !tool.target().equals(prepared.tool().orElseThrow().owner()) || !tool.reservation().equals(prepared.tool().orElseThrow().reservation())).isPresent()
                        || value.output().filter(output -> !output.access().equals(prepared.output().orElseThrow().access())
                            || !output.part().equals(prepared.output().orElseThrow().part()) || !output.account().equals(prepared.output().orElseThrow().account())
                            || !output.slot().equals(prepared.output().orElseThrow().slot()) || !output.output().equals(prepared.output().orElseThrow().extraction().output().getFirst())).isPresent())
                    throw new IllegalArgumentException("field completion replaced its retained effect or resource plan");
            });
        }
        public CellWork labour(WorkProgress next) { return new CellWork(intent, target, cell, before, outcome, next, execution, completed, sourceUse, expectedOutput); }
        /** Only after native execution proves that this attempt made no change. */
        public CellWork retryUnused() {
            if (execution.isEmpty() || completed.isPresent() || !progress.complete()) throw new IllegalArgumentException("field attempt is not an unused prepared effect");
            return new CellWork(DecisionIdentifiers.next(),target,cell,before,outcome,progress,Optional.empty(),Optional.empty(),sourceUse,expectedOutput);
        }
        public CellWork prepare(Execution next) { return new CellWork(intent, target, cell, before, outcome, progress, Optional.of(next), Optional.empty(), sourceUse, expectedOutput); }
        public CellWork finish(Completion next) { return new CellWork(intent, target, cell, before, outcome, progress, execution, Optional.of(next), sourceUse, expectedOutput); }
    }
    /** Only one addressed stock consequence is delivered at a time. */
    public record Stock(ResourceStockChange request) {
        public Stock {
            Objects.requireNonNull(request);
            if (!(request instanceof ResourceStockChange.Borrow || request instanceof ResourceStockChange.Transfer || request instanceof ResourceStockSourceTransfer || request instanceof ResourceStockColdChange.Transfer
                    || request instanceof ResourceStockChange.Release)) throw new IllegalArgumentException("field stock continuation has another consequence kind");
        }
        public ResourceStockChange.Borrow access() {
            return switch (request) {
                case ResourceStockChange.Borrow value -> value;
                case ResourceStockChange.Transfer value -> value.access();
                case ResourceStockSourceTransfer value -> value.access();
                case ResourceStockColdChange.Transfer value -> value.access();
                case ResourceStockChange.Release value -> value.access();
                default -> throw new IllegalStateException("invalid field stock continuation");
            };
        }
    }
    public CultivationJob {
        Objects.requireNonNull(admission); Objects.requireNonNull(site); Objects.requireNonNull(phase); Objects.requireNonNull(equipment);
        Objects.requireNonNull(toolRequest); Objects.requireNonNull(work); Objects.requireNonNull(stock); Objects.requireNonNull(delivery); Objects.requireNonNull(returnTo); Objects.requireNonNull(release);
        var controller = admission.operation().producer(); var execution = admission.successor();
        if (controller.kind() != CanonicalOwnerId.Kind.CULTIVATION || admission.activity().kind() != ActorActivityKind.FIELD_HARVEST || changedAt < 0
                || equipment.filter(value -> !value.claim().operation().producer().equals(controller) || !ExactEquipmentState.borrowerMatches(value.claim(), execution)
                    || !value.returning().endpoint().settlementId().equals(controller.subject())).isPresent() || release.isPresent() != (phase == Phase.RELEASING)
                || release.filter(value -> !value.execution().equals(execution)).isPresent()
                || toolRequest.filter(value -> equipment.filter(visit -> value.target().equals(visit.claim().target()) && value.operation().producer().equals(controller)).isEmpty()).isPresent()
                || equipment.isEmpty() && (stock.isPresent() || delivery.isPresent() || work.filter(value -> value.outcome() != ResourceFieldCycle.WorkOutcome.PLANTED).isPresent()
                    || switch (phase) { case RESERVING_TOOL, TO_TOOL, TAKE_TOOL, TO_STORE, DEPOSIT, SELECT_STORE, TO_RETURN_TOOL, RETURN_TOOL, RELEASE_TOOL -> true; default -> false; })
                || work.filter(value -> !value.target().siteId().equals(site) || value.execution().filter(effect -> !effect.worker().controller().equals(controller)
                    || !effect.worker().execution().actorId().equals(execution.actorId()) || !effect.worker().execution().activityOwnerId().equals(execution.activityOwnerId())).isPresent()).isPresent()
                || stock.filter(value -> !value.access().client().equals(controller) || !value.access().activity().execution().actorId().equals(execution.actorId())).isPresent()
                || delivery.filter(value -> !value.ownerId().equals(execution.activityOwnerId()) || !value.actorId().equals(execution.actorId())
                    || value.direction() != ActorContainerItemOrder.Direction.PLACE).isPresent()
                || (phase == Phase.TO_CELL || phase == Phase.WORK || phase == Phase.EFFECT || phase == Phase.ACKNOWLEDGE) && work.isEmpty()
                || phase == Phase.EFFECT && work.orElseThrow().execution().isEmpty() || phase == Phase.ACKNOWLEDGE && work.orElseThrow().completed().isEmpty()
                || (phase == Phase.TO_STORE || phase == Phase.DEPOSIT) && delivery.isEmpty())
            throw new IllegalArgumentException("farmer continuation lost its admitted worker, phase or resource reference");
    }
    public Optional<ResidentAuthorityState.Grant> activeGrant(ResidentAuthorityState authority) {
        if (!authority.owner().equals(admission.target())) return Optional.empty();
        return authority.current().filter(grant -> grant.controller().equals(admission.operation().producer()) && grant.execution().activityOwnerId().equals(id())
                && grant.execution().activityKind() == ActorActivityKind.FIELD_HARVEST && authority.permitsActuation(grant.execution()));
    }
    public SubjectId actor() { return admission.target().subject(); }
    public SubjectId id() { return admission.successor().activityOwnerId(); }
    public SubjectId cargoAccount() { return new SubjectId(id().value() + "-crop"); }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder> movementOrder() {
        return goal().map(point -> new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(id(), actor(), phase().wireTag(),
                work().map(value -> value.target().generation() + 1).orElse(1L), List.of(point), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION));
    }
    public Optional<SurfaceAnchor> goal() {
        return switch (phase) {
            case TO_TOOL, TAKE_TOOL -> Optional.of(toolClaim().source().station());
            case TO_CELL, WORK -> work.map(value -> value.cell().workstation());
            case TO_STORE, DEPOSIT -> delivery.map(ActorContainerItemOrder::station);
            case TO_RETURN_TOOL, RETURN_TOOL -> Optional.of(toolReturn().endpoint().station());
            default -> Optional.empty();
        };
    }
    public CultivationJob transition(Phase next, Optional<ExactEquipmentChange> tool, Optional<CellWork> cell, Optional<Stock> resources,
            Optional<ActorContainerItemOrder> deposit, Optional<ResidentAuthorityChange.Release> released, long tick) {
        return new CultivationJob(admission, site, next, equipment, tool, cell, resources, deposit, returnTo, released, tick);
    }
    public CultivationJob resumed(ResidentAuthorityState.Grant grant, long tick) {
        return new CultivationJob(grant.request(), site, phase == Phase.RELEASING ? Phase.CLEARING : phase,
                equipment, toolRequest, work, stock, delivery, returnTo, Optional.empty(), tick);
    }
    /** The same farmer and tool go on in another field. Nothing of the finished one may remain in hand. */
    CultivationJob movedTo(SubjectId field, long tick) {
        if (phase != Phase.SELECT_CELL || equipment.isEmpty() || field.equals(site) || toolRequest.isPresent() || work.isPresent()
                || stock.isPresent() || delivery.isPresent() || release.isPresent())
            throw new IllegalArgumentException("a farmer cannot change fields with unfinished work or cargo");
        return new CultivationJob(admission, field, phase, equipment, toolRequest, work, stock, delivery, returnTo, release, tick);
    }
    /** Closing jobs have already settled their equipment. */
    public boolean retainsToolClaim() { return equipment.isPresent() && phase != Phase.CLEARING && phase != Phase.RELEASING; }
    public CultivationJob phase(Phase next, long tick) { return new CultivationJob(admission, site, next, equipment, toolRequest, work, stock, delivery, returnTo, release, tick); }
    /** Changing the receiving visit retains the original tool loan and custody. */
    public CultivationJob returning(ToolReturn destination, long tick) {
        if ((phase != Phase.TO_RETURN_TOOL && phase != Phase.RETURN_TOOL) || toolRequest.isPresent() || stock.isPresent())
            throw new IllegalArgumentException("submitted field tool return cannot be redirected");
        return new CultivationJob(admission, site, Phase.TO_RETURN_TOOL, toolClaim(), destination, Optional.empty(), work, stock, delivery, returnTo, release, tick);
    }
}
