package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.Objects;
import java.util.Optional;
import java.util.Map;
import io.farfrontier.palemirror.frontier.v3.model.ownership.OwnerIntentReference;

/** One station-owned operation. An order refers to it; the resident does not own its clock. */
public record ProductionOperation(Id id, SubjectId stationId, SubjectId orderId,
                                  ProductionRecipe.Id recipeId, InputCustody inputCustody, SubjectId outputId,
                                  int inputQuantity, int outputQuantity,
                                  Optional<WorkProgress> progress, boolean transformed, Initiator initiator, Optional<ProductionStationClock.Attendance> attendance,
                                  Optional<OwnerIntentReference> intent) {
    public ProductionOperation(Id id, SubjectId stationId, SubjectId orderId, ProductionRecipe.Id recipeId, InputCustody inputCustody,
            SubjectId outputId, int inputQuantity, int outputQuantity, Optional<WorkProgress> progress, boolean transformed,
            Initiator initiator, Optional<ProductionStationClock.Attendance> attendance) {
        this(id, stationId, orderId, recipeId, inputCustody, outputId, inputQuantity, outputQuantity, progress, transformed, initiator, attendance, Optional.empty());
    }
    public sealed interface Initiator permits OrderInitiator, PlayerInitiator, SettlementInitiator { }
    /** Explicit institution mandate; the station owns the operation, not a retained worker/job. */
    public record SettlementInitiator(SubjectId settlementId) implements Initiator {
        public SettlementInitiator { Objects.requireNonNull(settlementId); }
    }
    public record OrderInitiator(ProductionOrderKind kind, SubjectId orderId) implements Initiator {
        public OrderInitiator { Objects.requireNonNull(kind); Objects.requireNonNull(orderId); }
    }
    public enum PlayerAttendanceIntent {
        RUN_REQUESTED(1), PAUSED(2);
        private final int wireTag;
        PlayerAttendanceIntent(int wireTag) { this.wireTag = wireTag; }
        public int wireTag() { return wireTag; }
        public static PlayerAttendanceIntent fromWireTag(int tag) {
            return switch (tag) {
                case 1 -> RUN_REQUESTED; case 2 -> PAUSED;
                default -> throw new IllegalArgumentException("unknown player station attendance intent");
            };
        }
    }
    /** Player consent is independent of the current, expiring physical attendance lease. */
    public record PlayerInitiator(java.util.UUID playerId, PlayerAttendanceIntent attendanceIntent) implements Initiator {
        public PlayerInitiator { Objects.requireNonNull(playerId); Objects.requireNonNull(attendanceIntent); }
    }
    public record Id(SubjectId value) {
        public Id { Objects.requireNonNull(value, "production operation identity"); }
    }
    public sealed interface InputCustody permits ExactInput, FungibleInput, RepairInput {
        default Optional<FungibleInput> materials() {
            return switch (this) {
                case ExactInput ignored -> Optional.empty();
                case FungibleInput value -> Optional.of(value);
                case RepairInput value -> Optional.of(value.materialsInput());
            };
        }
        default Optional<ExactItemStack> maintenanceTarget() {
            return this instanceof RepairInput repair ? Optional.of(repair.target()) : Optional.empty();
        }
    }
    /** The target is retained independently from consumed materials; it is never a fungible ingredient. */
    public record RepairInput(FungibleInput materialsInput, ExactItemStack target) implements InputCustody {
        public RepairInput {
            Objects.requireNonNull(materialsInput); Objects.requireNonNull(target);
            if (target.count() != 1 || target.condition().maximumDamage() == 0 || target.condition().damage() == 0
                    || !(target.custody() instanceof InventoryCustody.ContainerSlot))
                throw new IllegalArgumentException("maintenance requires one damaged individual in station custody");
        }
    }
    public record ExactInput(SubjectId itemId) implements InputCustody {
        public ExactInput { Objects.requireNonNull(itemId); }
    }
    public record FungibleInput(SubjectId accountId, Map<SubjectId, Integer> lots,
                                Map<SubjectId, Integer> claims) implements InputCustody {
        public FungibleInput {
            Objects.requireNonNull(accountId); lots = Map.copyOf(Objects.requireNonNull(lots));
            claims = Map.copyOf(Objects.requireNonNull(claims));
            if (lots.isEmpty() || lots.size() > 64 || claims.size() > 64
                    || lots.values().stream().anyMatch(value -> value < 1 || value > 64)
                    || claims.values().stream().anyMatch(value -> value < 1 || value > 64)
                    || !claims.isEmpty() && claims.values().stream().mapToInt(Integer::intValue).sum()
                        != lots.values().stream().mapToInt(Integer::intValue).sum())
                throw new IllegalArgumentException("station operation needs its exact bounded input allocation");
        }
    }
    public ProductionOperation {
        Objects.requireNonNull(intent);
        if (intent.filter(value -> !value.owner().subject().equals(stationId) || !value.subject().equals(outputId)).isPresent())
            throw new IllegalArgumentException("station operation changed its accepted intention");
        Objects.requireNonNull(id); Objects.requireNonNull(stationId); Objects.requireNonNull(orderId);
        Objects.requireNonNull(recipeId); Objects.requireNonNull(inputCustody); Objects.requireNonNull(outputId);
        Objects.requireNonNull(initiator); attendance = Objects.requireNonNull(attendance);
        progress = Objects.requireNonNull(progress);
        if (inputQuantity < 1 || inputQuantity > 64 || outputQuantity < 1 || outputQuantity > 64
                || inputCustody.materials().filter(input -> input.lots().values().stream()
                    .mapToInt(Integer::intValue).sum() != inputQuantity).isPresent()
                || inputCustody instanceof RepairInput repair && !repair.target().id().equals(outputId)
                || transformed && progress.filter(WorkProgress::complete).isEmpty()
                || initiator instanceof PlayerInitiator player && player.attendanceIntent() == PlayerAttendanceIntent.PAUSED
                    && (progress.filter(WorkProgress::running).isPresent() || attendance.isPresent())
                || initiator instanceof OrderInitiator order && !order.orderId().equals(orderId))
            throw new IllegalArgumentException("invalid bounded station operation");
    }
    public ProductionOperation withProgress(WorkProgress value) {
        if (transformed) throw new IllegalArgumentException("transformed operation cannot accrue work");
        return new ProductionOperation(id, stationId, orderId, recipeId, inputCustody, outputId, inputQuantity,
                outputQuantity, Optional.of(value), false, initiator, attendance, intent);
    }
    public ProductionOperation withAttendance(WorkProgress value, Optional<ProductionStationClock.Attendance> present) {
        if (transformed) throw new IllegalArgumentException("transformed operation cannot claim attendance");
        return new ProductionOperation(id, stationId, orderId, recipeId, inputCustody, outputId, inputQuantity,
                outputQuantity, Optional.of(value), false, initiator, present, intent);
    }
    /** Independent stock publication may already contain this operation's
     * consumption while the station projection still precedes transformation. */
    public boolean materialsPresent(FungibleResourceLedger resources) {
        return inputCustody.materials().filter(input -> {
            var account = resources.accounts().get(input.accountId());
            return account != null && input.lots().entrySet().stream().allMatch(entry -> resources.lots().containsKey(entry.getKey())
                    && account.lotQuantities().getOrDefault(entry.getKey(), 0) >= entry.getValue());
        }).isPresent();
    }
    public boolean complete() { return progress.filter(WorkProgress::complete).isPresent(); }
    public ProductionOperation withPlayerAttendanceIntent(PlayerAttendanceIntent intent) {
        if (!(initiator instanceof PlayerInitiator player) || transformed)
            throw new IllegalArgumentException("attendance consent belongs only to an unfinished player operation");
        return new ProductionOperation(id, stationId, orderId, recipeId, inputCustody, outputId, inputQuantity,
                outputQuantity, progress, false, new PlayerInitiator(player.playerId(), intent), attendance, this.intent);
    }
    public SubjectId outputClaimId() { return outputClaimId(id); }
    public static SubjectId outputClaimId(Id id) { return new SubjectId("claim:station-output-" + id.value().value().replace(':', '-')); }
    public ProductionOperation confirmTransformation() {
        if (!complete() || transformed) throw new IllegalArgumentException("station transformation has no unconsumed completion");
        return new ProductionOperation(id, stationId, orderId, recipeId, inputCustody, outputId, inputQuantity,
                outputQuantity, progress, true, initiator, Optional.empty(), intent);
    }
    /** Stable submitted plan; paid work and transformation are station-owned progress. */
    public boolean samePlan(ProductionOperation other) {
        return id.equals(other.id()) && stationId.equals(other.stationId()) && orderId.equals(other.orderId()) && recipeId.equals(other.recipeId())
                && inputCustody.equals(other.inputCustody()) && outputId.equals(other.outputId()) && inputQuantity == other.inputQuantity()
                && outputQuantity == other.outputQuantity() && initiator.equals(other.initiator()) && intent.equals(other.intent());
    }


}
