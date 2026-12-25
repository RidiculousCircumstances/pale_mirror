package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.tooling.ToolUse;
import io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute;
import io.farfrontier.palemirror.frontier.v3.model.supply.LocalHaul;
import java.util.*;

/** One worker at a finite surveyed cut, with one paid block retained at a time.
 * Different tools or cargo types drain through the shared resource owners. */
public record MiningJob(ResidentAuthorityChange.Acquire admission, Phase phase,
        ExactEquipmentChange.Reserve toolClaim, ShipmentEndpoint toolReturn, InventoryCustody.ContainerSlot returnSlot,
        Optional<ExactEquipmentChange> toolRequest, Optional<Work> work, Optional<ResourceStockChange> stock,
        Optional<ActorContainerItemOrder> delivery, SurfaceAnchor returnTo, Optional<ResidentAuthorityChange.Release> release,
        long movementRevision, long changedAt) {
    public enum Phase {
        ADMITTING(1), RESERVING_TOOL(2), TO_TOOL(3), TAKE_TOOL(4), TO_FACE(5), WORK(6), EFFECT(7), ACKNOWLEDGE(8),
        TO_STORE(9), DEPOSIT(10), TO_RETURN_TOOL(11), RETURN_TOOL(12), RELEASE_TOOL(13), CLEARING(14), RELEASING(15), DRAIN(16);
        private final int tag;
        Phase(int tag) { this.tag = tag; }
        public int wireTag() { return tag; }
        public static Phase require(int tag) {
            return switch (tag) {
                case 1 -> ADMITTING; case 2 -> RESERVING_TOOL; case 3 -> TO_TOOL; case 4 -> TAKE_TOOL; case 5 -> TO_FACE; case 6 -> WORK;
                case 7 -> EFFECT; case 8 -> ACKNOWLEDGE; case 9 -> TO_STORE; case 10 -> DEPOSIT; case 11 -> TO_RETURN_TOOL;
                case 12 -> RETURN_TOOL; case 13 -> RELEASE_TOOL; case 14 -> CLEARING; case 15 -> RELEASING; case 16 -> DRAIN;
                default -> throw new IllegalArgumentException("unknown mining job phase");
            };
        }
    }
    public record Cargo(ResourceLot part, SubjectId account, ActorItemSlot.Pocket slot) {
        public Cargo { Objects.requireNonNull(part); Objects.requireNonNull(account); Objects.requireNonNull(slot); }
    }
    public record Execution(UUID intent, ResidentAuthorityState.Grant worker, Optional<ActorActuationId> hot, Optional<OwnedWorkEffect.ColdResult> cold,
            long sourceGeneration, ToolUse tool, ResourceStockChange.Borrow access, Optional<Cargo> cargo, BlockExtraction extraction) {
        public Execution {
            Objects.requireNonNull(intent); Objects.requireNonNull(worker); Objects.requireNonNull(hot); Objects.requireNonNull(cold); Objects.requireNonNull(tool);
            Objects.requireNonNull(access); Objects.requireNonNull(cargo); Objects.requireNonNull(extraction);
            if (hot.isPresent() == cold.isPresent() || sourceGeneration < 0 || cold.isPresent() && sourceGeneration < 1
                    || worker.controller().kind() != CanonicalOwnerId.Kind.EXTRACTION || worker.execution().activityKind() != ActorActivityKind.EXTRACTION
                    || !access.activity().equals(worker) || !access.client().equals(worker.controller()) || !extraction.execution().equals(worker.execution())
                    || !tool.before().custody().equals(new InventoryCustody.Actor(worker.execution().actorId()))
                    || hot.filter(value -> !value.execution().equals(worker.execution())).isPresent()
                    || cold.filter(value -> !value.actor().body().owner().subject().equals(worker.execution().actorId())
                        || !value.actor().body().owner().world().equals(worker.controller().world())).isPresent()
                    || cargo.isPresent() != !extraction.output().isEmpty() || extraction.output().size() > 1
                    || cargo.filter(value -> !value.part().economicOwnerId().equals(worker.controller().subject())
                        || !value.part().itemKind().equals(extraction.output().getFirst().itemKind()) || value.part().quantity() > 64 || !value.part().lineage().isEmpty()).isPresent())
                throw new IllegalArgumentException("mining child lost its exact source, worker, tool or cargo plan");
        }
    }
    public record Completion(OwnedWorkEffect effect, ExactEquipmentChange.WorkUsed tool, Optional<ResourceExtractionAccrued> output) {
        public Completion {
            Objects.requireNonNull(effect); Objects.requireNonNull(tool); Objects.requireNonNull(output);
            if (!tool.effect().equals(effect) || output.filter(value -> !value.effect().equals(effect)).isPresent())
                throw new IllegalArgumentException("mining child mixed different resource effects");
        }
        public OwnerWorkResultDependency result() { return new OwnerWorkResultDependency(effect, Optional.of(tool), output); }
    }
    public record Work(SubjectId site, long cell, long targetCell, long sourceRevision, SurfaceAnchor station, BlockExtraction extraction,
            WorkProgress progress, Optional<Execution> execution, Optional<Completion> completed, Optional<SourceProductionRequest.Use> sourceUse) {
        public Work(SubjectId site, long cell, long targetCell, long sourceRevision, SurfaceAnchor station, BlockExtraction extraction,
                WorkProgress progress, Optional<Execution> execution, Optional<Completion> completed) {
            this(site, cell, targetCell, sourceRevision, station, extraction, progress, execution, completed, Optional.empty());
        }
        public Work {
            Objects.requireNonNull(site); Objects.requireNonNull(station); Objects.requireNonNull(extraction); Objects.requireNonNull(progress);
            Objects.requireNonNull(execution); Objects.requireNonNull(completed); Objects.requireNonNull(sourceUse);
            if (cell < 1 || targetCell < 1 || sourceRevision < 1 || execution.isPresent() && !progress.complete() || completed.isPresent() && execution.isEmpty())
                throw new IllegalArgumentException("mining work lost its exact paid source");
            execution.ifPresent(value -> {
                if (!value.extraction().equals(extraction)) throw new IllegalArgumentException("mining execution replaced its declared cut");
            });
            completed.ifPresent(value -> {
                var prepared = execution.orElseThrow();
                if (!value.effect().intent().equals(prepared.intent()) || !value.effect().activity().equals(prepared.worker())
                        || !value.effect().hotActor().equals(prepared.hot()) || !value.effect().coldResult().equals(prepared.cold())
                        || !value.tool().use().equals(prepared.tool()) || value.output().isPresent() != prepared.cargo().isPresent()
                        || value.output().filter(output -> !output.access().equals(prepared.access())
                            || !output.part().equals(prepared.cargo().orElseThrow().part()) || !output.account().equals(prepared.cargo().orElseThrow().account())
                            || !output.slot().equals(prepared.cargo().orElseThrow().slot()) || !output.output().equals(extraction.output().getFirst())).isPresent())
                    throw new IllegalArgumentException("mining completion replaced its retained resource plan");
            });
        }
        public boolean matchesCurrent(ExtractionOwnerState.Source source) {
            try { requireCurrent(source); return true; }
            catch (IllegalArgumentException changed) { return false; }
        }
        public ExtractionLayout.Cell requireCurrent(ExtractionOwnerState.Source source) {
            if (!site.equals(source.deposit().site().id())) throw new IllegalArgumentException("mining work lost its admitted site");
            source.deposit().site().layout().require(targetCell);
            var declaration = source.deposit().site().layout().require(cell); var current = source.deposit().cells().get(cell);
            if (current.revision() != sourceRevision || current.disposition() != ExtractionDeposit.Disposition.PRESENT
                    || !declaration.workstation().equals(station) || !declaration.source().equals(extraction.target()) || !declaration.definition().equals(extraction.definition())
                    || !source.deposit().remainingCuts(targetCell).contains(cell)
                    || source.deposit().available(Set.of()).stream().noneMatch(value -> value.id() == cell))
                throw new IllegalArgumentException("mining work source changed or clearance is not ready");
            return declaration;
        }
        public Work labour(WorkProgress next) { return new Work(site, cell, targetCell, sourceRevision, station, extraction, next, execution, completed, sourceUse); }
        public Work prepare(Execution next) { return new Work(site, cell, targetCell, sourceRevision, station, extraction, progress, Optional.of(next), Optional.empty(), sourceUse); }
        public Work finish(Completion next) { return new Work(site, cell, targetCell, sourceRevision, station, extraction, progress, execution, Optional.of(next), sourceUse); }
        public Work source(SourceProductionRequest.Use use) { return new Work(site, cell, targetCell, sourceRevision, station, extraction, progress, execution, completed, Optional.of(use)); }
    }
    public MiningJob {
        Objects.requireNonNull(admission); Objects.requireNonNull(phase); Objects.requireNonNull(toolClaim); Objects.requireNonNull(toolReturn); Objects.requireNonNull(returnSlot);
        Objects.requireNonNull(toolRequest); Objects.requireNonNull(work); Objects.requireNonNull(stock); Objects.requireNonNull(delivery); Objects.requireNonNull(returnTo); Objects.requireNonNull(release);
        var controller = admission.operation().producer(); var execution = admission.successor();
        if (controller.kind() != CanonicalOwnerId.Kind.EXTRACTION || execution.activityKind() != ActorActivityKind.EXTRACTION || movementRevision < 1 || changedAt < 0
                || !toolClaim.operation().producer().equals(controller) || !ExactEquipmentState.borrowerMatches(toolClaim, execution)
                || !toolReturn.settlementId().equals(controller.subject()) || !returnSlot.containerId().equals(toolReturn.containerId())
                || toolRequest.filter(value -> !value.target().equals(toolClaim.target()) || !value.operation().producer().equals(controller)).isPresent()
                || work.filter(value -> !value.extraction().execution().equals(execution)).isPresent()
                || stock.filter(value -> !access(value).client().equals(controller) || !access(value).activity().execution().equals(execution)).isPresent()
                || delivery.filter(value -> !value.ownerId().equals(execution.activityOwnerId()) || !value.actorId().equals(execution.actorId())
                    || value.direction() != ActorContainerItemOrder.Direction.PLACE).isPresent()
                || release.isPresent() != (phase == Phase.RELEASING) || release.filter(value -> !value.execution().equals(execution)).isPresent()
                || (phase == Phase.TO_FACE || phase == Phase.WORK || phase == Phase.EFFECT || phase == Phase.ACKNOWLEDGE) && work.isEmpty()
                || phase == Phase.EFFECT && work.orElseThrow().execution().isEmpty() || phase == Phase.ACKNOWLEDGE && work.orElseThrow().completed().isEmpty()
                || (phase == Phase.TO_STORE || phase == Phase.DEPOSIT) && delivery.isEmpty())
            throw new IllegalArgumentException("mining continuation lost its nominal worker, tree, item or phase");
    }
    public static Work prepare(ExtractionOwnerState.Source source, ExtractionLayout.Cell cell, long targetCell, ActorExecutionId execution,
            SubjectId job, FrontierRuleset rules, long tick) {
        var current = source.deposit().cells().get(cell.id());
        var extraction = BlockExtraction.prepareKnown(job.value() + "/cell-" + cell.id() + "/r" + current.revision() + "/g" + execution.generation(),
                execution, cell.source(), cell.definition(), current.knownBlock());
        var definition = rules.workCatalog().require(cell.definition().before().kind(), WorkOperation.EXTRACT);
        if (definition.capability() != HumanCapability.EXTRACTION) throw new IllegalArgumentException("mining labour has another capability");
        var work = new Work(source.deposit().site().id(), cell.id(), targetCell, current.revision(), cell.workstation(), extraction,
                WorkProgress.pending(definition.workUnits(), tick), Optional.empty(), Optional.empty());
        work.requireCurrent(source); return work;
    }
    public static Optional<ResourceStockChange> releaseStock(ResourceStockChange use) {
        var access = access(use);
        return Optional.of(new ResourceStockChange.Release(access.target(), new OwnerOperationId(access.client(), OwnerOperationId.Kind.RESOURCE_RELEASE, access.operation().sequence() + 1), access));
    }
    public static ResourceStockChange.Borrow access(ResourceStockChange request) {
        return switch (request) {
            case ResourceStockChange.Borrow value -> value;
            case ResourceStockChange.Transfer value -> value.access();
            case ResourceStockColdChange.Transfer value -> value.access();
            case ResourceStockChange.Release value -> value.access();
            default -> throw new IllegalArgumentException("mining continuation has another stock request");
        };
    }
    public Optional<ResidentAuthorityState.Grant> activeGrant(ResidentAuthorityState authority) {
        return authority.owner().equals(admission.target()) ? authority.current().filter(value -> value.controller().equals(admission.operation().producer())
                && value.execution().activityOwnerId().equals(id()) && value.execution().activityKind() == ActorActivityKind.EXTRACTION && authority.permitsActuation(value.execution())) : Optional.empty();
    }
    public SubjectId actor() { return admission.target().subject(); }
    public SubjectId id() { return admission.successor().activityOwnerId(); }
    /** One pocket per product kind; the first keeps the name older saves use. */
    public static final int MAXIMUM_CARGO_KINDS = 4;
    public List<SubjectId> cargoAccounts() {
        return java.util.stream.IntStream.rangeClosed(1, MAXIMUM_CARGO_KINDS)
                .mapToObj(index -> new SubjectId(id().value() + "-mineral" + (index == 1 ? "" : "-" + index))).toList();
    }
    /** The next load still on this worker's body, in stable order. */
    public Optional<SubjectId> loadedCargo(FungibleResourceLedger resources) {
        return cargoAccounts().stream().filter(id -> loaded(resources, id)).findFirst();
    }
    /** A held kind stays in its own pocket; another kind takes a free one. */
    public Optional<SubjectId> cargoAccount(FungibleResourceLedger resources, BlockExtraction.Output output) {
        Optional<SubjectId> empty = Optional.empty();
        for (var id : cargoAccounts()) {
            if (!loaded(resources, id)) { if (empty.isEmpty()) empty = Optional.of(id); continue; }
            var lots = resources.accounts().get(id).lotQuantities();
            if (resources.lots().get(lots.keySet().iterator().next()).itemKind().equals(output.itemKind()))
                return lots.values().stream().mapToInt(Integer::intValue).sum() + output.quantity() <= 64 ? Optional.of(id) : Optional.empty();
        }
        return empty.filter(id -> ActorConsumables.freePocket(resources, actor()).isPresent());
    }
    private static boolean loaded(FungibleResourceLedger resources, SubjectId id) {
        var account = resources.accounts().get(id); return account != null && !account.lotQuantities().isEmpty();
    }
    public Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder> movementOrder() {
        return goal().map(point -> new io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder(id(), actor(), phase().wireTag(),
                movementRevision(), List.of(point), TraversalCapability.PEDESTRIAN,
                io.farfrontier.palemirror.frontier.v3.model.navigation.MovementOrder.ArrivalPolicy.EXACT_STATION));
    }
    public Optional<SurfaceAnchor> goal() {
        return switch (phase) {
            case TO_TOOL, TAKE_TOOL -> Optional.of(toolClaim.source().station());
            case TO_FACE, WORK -> work.map(Work::station);
            case TO_STORE, DEPOSIT -> delivery.map(ActorContainerItemOrder::station);
            case TO_RETURN_TOOL, RETURN_TOOL -> Optional.of(toolReturn.station());
            default -> Optional.empty();
        };
    }
    public record Handoff(long afterTicks, SurfaceAnchor position) { }

    /** Estimate the earliest ordinary handoff after the current paid block,
     * its cargo and the exact tool return. A retained journey contributes its
     * actual remaining clock; unprepared onward legs use the local haul estimate. */
    public Optional<Handoff> forecastHandoff(SurfaceAnchor from, Optional<ActorBodyTravel> travel, long tick, double pace,
            OptionalLong remainingWorkTicks, boolean depositRequired, List<BlockPosition> receivers,
            SettlementDailySchedule calendar) {
        long elapsed = 0;
        var retained = travel.filter(route -> route.grant().execution().equals(admission.successor()))
                .map(ActorBodyTravel::journey).filter(TimedKnownRoute.class::isInstance).map(TimedKnownRoute.class::cast);
        if (retained.isPresent()) {
            var journey = retained.orElseThrow();
            elapsed = Math.max(0, journey.arrivalTick() - tick);
            from = journey.route().getLast();
        }
        if (phase == Phase.RELEASE_TOOL || phase == Phase.CLEARING || phase == Phase.RELEASING)
            return Optional.of(new Handoff(Math.addExact(elapsed, 1), from));
        boolean beforeTool = switch (phase) {
            case ADMITTING, RESERVING_TOOL, TO_TOOL, TAKE_TOOL -> true;
            default -> false;
        };
        if (beforeTool) {
            var tool = toolClaim.source().station();
            elapsed = Math.addExact(elapsed, Math.addExact(LocalHaul.walkTicks(from.manhattanDistance(tool), pace), 1));
            from = tool;
        }
        if (beforeTool || phase == Phase.TO_FACE || phase == Phase.WORK) {
            if (work.isEmpty() || remainingWorkTicks.isEmpty()) return Optional.empty();
            var face = work.orElseThrow().station();
            elapsed = Math.addExact(elapsed, LocalHaul.walkTicks(from.manhattanDistance(face), pace));
            long start = Math.addExact(tick, elapsed);
            long remaining = remainingWorkTicks.getAsLong();
            if (remaining > 0) {
                if (calendar.windowAt(start) != SettlementDailySchedule.Window.WORK) start = calendar.nextWindowBoundaryAfter(start);
                elapsed = calendar.workCompletionTick(start, remaining) - tick;
            }
            from = face;
        }
        if (depositRequired && phase != Phase.TO_RETURN_TOOL && phase != Phase.RETURN_TOOL) {
            var contact = from;
            var destination = delivery.map(ActorContainerItemOrder::station)
                    .or(() -> receivers.stream().min(Comparator.comparingLong(contact.support()::manhattanDistance)).map(SurfaceAnchor::new));
            if (destination.isEmpty()) return Optional.empty();
            elapsed = Math.addExact(elapsed, Math.addExact(LocalHaul.walkTicks(from.manhattanDistance(destination.orElseThrow()), pace), 1));
            from = destination.orElseThrow();
        }
        var returning = toolReturn.station();
        elapsed = Math.addExact(elapsed, Math.addExact(LocalHaul.walkTicks(from.manhattanDistance(returning), pace), 2));
        return Optional.of(new Handoff(elapsed, returning));
    }

    public MiningJob transition(Phase next, Optional<ExactEquipmentChange> tool, Optional<Work> labour, Optional<ResourceStockChange> resources,
            Optional<ActorContainerItemOrder> deposit, Optional<ResidentAuthorityChange.Release> released, long tick) {
        return new MiningJob(admission, next, toolClaim, toolReturn, returnSlot, tool, labour, resources, deposit, returnTo, released,
                next == phase ? movementRevision : Math.incrementExact(movementRevision), tick);
    }
    public MiningJob phase(Phase next, long tick) { return transition(next, toolRequest, work, stock, delivery, release, tick); }
    public MiningJob returning(ShipmentEndpoint destination, long tick) {
        if ((phase != Phase.TO_RETURN_TOOL && phase != Phase.RETURN_TOOL) || toolRequest.isPresent() || stock.isPresent())
            throw new IllegalArgumentException("submitted tool return cannot be redirected");
        return new MiningJob(admission, Phase.TO_RETURN_TOOL, toolClaim, destination, new InventoryCustody.ContainerSlot(destination.containerId(), 0),
                Optional.empty(), work, stock, delivery, returnTo, release, Math.incrementExact(movementRevision), tick);
    }

}
