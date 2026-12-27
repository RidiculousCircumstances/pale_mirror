package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.rest.ResidentFatigue;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;

/** One night's sleep: the walk to a bed, lying in it and getting up. How rested the person is belongs to their
 * fatigue; this says only where and how they sleep. Without a bed they sleep on the floor where they stand. */
public record HouseholdSleep(ResidentAuthorityChange.Acquire admission, Optional<SeatUse> bed, SettlementActivityState.Stage stage,
        long phaseAt, boolean asleep, SurfaceAnchor place, long routeRevision, Optional<ResidentAuthorityChange.Release> release) {
    public HouseholdSleep {
        Objects.requireNonNull(admission); Objects.requireNonNull(bed); Objects.requireNonNull(stage); Objects.requireNonNull(place); Objects.requireNonNull(release);
        if (admission.activity().kind() != ActorActivityKind.REST || phaseAt < 0 || routeRevision < 1
                || release.isPresent() != (stage == SettlementActivityState.Stage.RELEASING)
                || release.filter(value -> !value.execution().equals(admission.successor())).isPresent()
                || asleep && stage != SettlementActivityState.Stage.ACTIVE
                || bed.filter(use -> !use.execution().equals(admission.successor()) || use.place().kind() != BuildingSeat.Kind.BED
                        || !use.place().approach().equals(place)).isPresent()
                || stage == SettlementActivityState.Stage.RELEASING && !settled(bed))
            throw new IllegalArgumentException("sleep lost its admission, bed or stage");
    }
    public static HouseholdSleep admitting(ResidentAuthorityChange.Acquire admission, Optional<SeatPlace> bed, SurfaceAnchor here, long tick) {
        return new HouseholdSleep(admission, bed.map(place -> SeatUse.reserve(admission.successor(), place, tick)),
                SettlementActivityState.Stage.ADMITTING, tick, false, bed.map(SeatPlace::approach).orElse(here), 1, Optional.empty());
    }
    /** Lying down, being moved in or out of it, or still to be observed there. */
    public boolean bedSettled() { return settled(bed); }
    private static boolean settled(Optional<SeatUse> bed) {
        return bed.filter(use -> use.phase() == SeatUse.Phase.SEATED || use.pendingBody().isPresent()).isEmpty();
    }
    /** Up again and only waiting for the resident to accept the release: free for the next activity. */
    public boolean occupies() { return stage != SettlementActivityState.Stage.RELEASING; }
    public ResidentFatigue.Mode mode() {
        return !asleep ? ResidentFatigue.Mode.AWAKE : bed.isPresent() ? ResidentFatigue.Mode.IN_BED : ResidentFatigue.Mode.ON_FLOOR;
    }
    public HouseholdSleep active(long tick) { return with(bed, SettlementActivityState.Stage.ACTIVE, tick, asleep, place, routeRevision, Optional.empty()); }
    public HouseholdSleep fellAsleep(long tick) { return with(bed, stage, tick, true, place, routeRevision, Optional.empty()); }
    /** The bed turned out to be taken, gone or out of reach. */
    public HouseholdSleep onFloor(SurfaceAnchor here, long tick) {
        if (!bedSettled()) throw new IllegalArgumentException("an occupied bed is left before another place is chosen");
        return with(Optional.empty(), stage, tick, false, here, Math.incrementExact(routeRevision), Optional.empty());
    }
    public HouseholdSleep lying(SeatUse next, long tick) {
        if (bed.isEmpty() || !bed.orElseThrow().place().equals(next.place())) throw new IllegalArgumentException("sleep cannot change beds by a receipt");
        boolean lay = bed.orElseThrow().phase() != SeatUse.Phase.SEATED && next.phase() == SeatUse.Phase.SEATED;
        return with(Optional.of(next), stage, lay && !asleep ? tick : phaseAt, asleep || lay && stage == SettlementActivityState.Stage.ACTIVE, place, routeRevision, release);
    }
    public HouseholdSleep rising(long tick) { return with(bed, SettlementActivityState.Stage.CLEARING, tick, false, place, routeRevision, Optional.empty()); }
    public HouseholdSleep releasing(ResidentAuthorityChange.Release request, long tick) {
        return with(bed, SettlementActivityState.Stage.RELEASING, tick, false, place, routeRevision, Optional.of(request));
    }
    private HouseholdSleep with(Optional<SeatUse> bed, SettlementActivityState.Stage stage, long tick, boolean asleep, SurfaceAnchor place,
            long route, Optional<ResidentAuthorityChange.Release> release) {
        return new HouseholdSleep(admission, bed, stage, tick, asleep, place, route, release);
    }
}
