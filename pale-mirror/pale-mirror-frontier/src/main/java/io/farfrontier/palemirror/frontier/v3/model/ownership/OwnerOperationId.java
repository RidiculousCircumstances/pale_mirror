package io.farfrontier.palemirror.frontier.v3.model.ownership;

import java.util.Objects;

/** A retained semantic operation; delivery retries reuse the complete same value. */
public record OwnerOperationId(CanonicalOwnerId producer, Kind kind, long sequence) {
    public enum Kind {
        ACTIVITY_ACQUIRE(1), ACTIVITY_RELEASE(2), ACTIVITY_RESUME(3), ACTIVITY_RETIRE(4),
        EQUIPMENT_RESERVE(5), EQUIPMENT_RELEASE(6), GUARD_RECRUITMENT_OFFER(7),
        EQUIPMENT_TRANSFER(8), EQUIPMENT_NATIVE_OUTCOME(9), EQUIPMENT_NATIVE_CLOSED(10),
        MELEE_EQUIPMENT_USE(11), MELEE_EQUIPMENT_OUTCOME(12), MELEE_EQUIPMENT_CLOSED(13),
        EQUIPMENT_DEATH_PREPARE(14), EQUIPMENT_DEATH_OUTCOME(15), EQUIPMENT_DEATH_CLOSED(16),
        RESOURCE_BORROW(17), RESOURCE_RELEASE(18), RESOURCE_TRANSFER(19), RESOURCE_CONSUME(20), RESOURCE_OUTCOME(21), RESOURCE_CLOSED(22), RESOURCE_LAYOUT_OBSERVED(23),
        RANGED_EQUIPMENT_USE(24), RANGED_EQUIPMENT_OUTCOME(25), RANGED_EQUIPMENT_CLOSED(26),
        RESOURCE_NATIVE_PREPARE(27), RESOURCE_NATIVE_OUTCOME(28), RESOURCE_NATIVE_CLOSED(29), RESOURCE_NATIVE_ACKNOWLEDGED(30), RESOURCE_NATIVE_UNUSED(31),
        EQUIPMENT_PICKUP_PREPARE(32), EQUIPMENT_PICKUP_OUTCOME(33), EQUIPMENT_PICKUP_CLOSED(34),
        EQUIPMENT_TOSS_PREPARE(35), EQUIPMENT_TOSS_OUTCOME(36), EQUIPMENT_TOSS_CLOSED(37),
        EQUIPMENT_LOSS_PREPARE(38), EQUIPMENT_LOSS_OUTCOME(39), EQUIPMENT_LOSS_CLOSED(40),
        EQUIPMENT_MENU_MOVE_PREPARE(41), EQUIPMENT_MENU_MOVE_OUTCOME(42), EQUIPMENT_MENU_MOVE_CLOSED(43), EQUIPMENT_CONTAINER_DROP_PREPARE(44),
        EQUIPMENT_ACTOR_DROP_PREPARE(45), EQUIPMENT_ACTOR_DROP_OUTCOME(46), EQUIPMENT_ACTOR_DROP_CLOSED(47),
        RESOURCE_SOURCE_LOAD(48), RESOURCE_SOURCE_LOADED(49), RESOURCE_SOURCE_DETACHED(50), RESOURCE_SOURCE_CONFLICT(51), RESOURCE_STATION_USE(52),
        CONTAINER_COLD_USE(53), CONTAINER_COLD_RELEASE(54), EQUIPMENT_COLD_TRANSFER(55), EQUIPMENT_COLD_APPLIED(56), EQUIPMENT_COLD_CLOSED(57), EQUIPMENT_WORK_USED(58), RESOURCE_EXTRACTION_ACCRUED(59);
        private final int wireTag;
        Kind(int wireTag) { this.wireTag = wireTag; }
        public int wireTag() { return wireTag; }
        public static Kind require(int tag) {
            for (var kind : values()) if (kind.wireTag == tag) return kind;
            throw new IllegalArgumentException("unknown owner operation kind");
        }
    }

    public OwnerOperationId {
        Objects.requireNonNull(producer, "operation producer");
        Objects.requireNonNull(kind, "operation kind");
        if (sequence < 1) throw new IllegalArgumentException("operation sequence must be positive");
    }
}
