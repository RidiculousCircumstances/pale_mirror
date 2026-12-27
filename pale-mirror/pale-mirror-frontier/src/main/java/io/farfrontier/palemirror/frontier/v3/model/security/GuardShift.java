package io.farfrontier.palemirror.frontier.v3.model.security;

import java.util.Optional;

/** Which half of the day a guard stands watch. Kept with the appointment, so a replacement never reshuffles the others. */
public enum GuardShift {
    DAY(1), NIGHT(2);
    private final int tag;
    GuardShift(int tag) { this.tag = tag; }
    public static int wireTag(Optional<GuardShift> shift) { return shift.map(value -> value.tag).orElse(0); }
    /** Guards appointed before there were shifts have none and stand watch as they always did. */
    public static Optional<GuardShift> fromWireTag(int tag) {
        for (var value : values()) if (value.tag == tag) return Optional.of(value);
        if (tag != 0) throw new IllegalArgumentException("unknown guard shift");
        return Optional.empty();
    }
}
