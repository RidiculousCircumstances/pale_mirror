package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.rest.*;
import io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSeat;
import io.farfrontier.palemirror.frontier.v3.model.seating.*;
import java.util.*;

/** One night's sleep or one spell of free time: the walk to a bed, a bench or a meeting place, staying there and getting up.
 * How rested or bored the person is belongs to their needs; this says only where and how they rest. Without a bed they
 * sleep on the floor where they stand, without a seat they stand about. */
public record HouseholdRest(ResidentAuthorityChange.Acquire admission, Optional<SeatUse> seat, SettlementActivityState.Stage stage,
        long phaseAt, boolean settled, SurfaceAnchor place, long routeRevision, Optional<ResidentAuthorityChange.Release> release) {
    public HouseholdRest {
        Objects.requireNonNull(admission); Objects.requireNonNull(seat); Objects.requireNonNull(stage); Objects.requireNonNull(place); Objects.requireNonNull(release);
        if (admission.activity().kind() != ActorActivityKind.REST && admission.activity().kind() != ActorActivityKind.LEISURE || phaseAt < 0 || routeRevision < 1
                || release.isPresent() != (stage == SettlementActivityState.Stage.RELEASING)
                || release.filter(value -> !value.execution().equals(admission.successor())).isPresent()
                || settled && stage != SettlementActivityState.Stage.ACTIVE
                || seat.filter(use -> !use.execution().equals(admission.successor()) || (use.place().kind() == BuildingSeat.Kind.BED) != (admission.activity().kind() == ActorActivityKind.REST)
                        || !use.place().approach().equals(place)).isPresent()
                || stage == SettlementActivityState.Stage.RELEASING && !clear(seat))
            throw new IllegalArgumentException("rest lost its admission, place or stage");
    }
    public static HouseholdRest admitting(ResidentAuthorityChange.Acquire admission, Optional<SeatPlace> seat, SurfaceAnchor here, long tick) {
        return new HouseholdRest(admission, seat.map(place -> SeatUse.reserve(admission.successor(), place, tick)),
                SettlementActivityState.Stage.ADMITTING, tick, false, seat.map(SeatPlace::approach).orElse(here), 1, Optional.empty());
    }
    /** Lying down, being moved in or out of it, or still to be observed there. */
    public boolean seatSettled() { return clear(seat); }
    private static boolean clear(Optional<SeatUse> seat) {
        return seat.filter(use -> use.phase() == SeatUse.Phase.SEATED || use.pendingBody().isPresent()).isEmpty();
    }
    /** Up again and only waiting for the resident to accept the release: free for the next activity. */
    public boolean occupies() { return stage != SettlementActivityState.Stage.RELEASING; }
    public boolean sleeping() { return admission.activity().kind() == ActorActivityKind.REST; }
    public boolean asleep() { return settled && sleeping(); }
    public boolean atLeisure() { return settled && !sleeping(); }
    public ResidentRecreation.Mode recreation() {
        return asleep() ? ResidentRecreation.Mode.ASLEEP : atLeisure() ? ResidentRecreation.Mode.AT_LEISURE : ResidentRecreation.Mode.BUSY;
    }
    public ResidentFatigue.Mode mode() {
        return !asleep() ? ResidentFatigue.Mode.AWAKE : seat.isPresent() ? ResidentFatigue.Mode.IN_BED : ResidentFatigue.Mode.ON_FLOOR;
    }
    public HouseholdRest active(long tick) { return with(seat, SettlementActivityState.Stage.ACTIVE, tick, settled, place, routeRevision, Optional.empty()); }
    public HouseholdRest begun(long tick) { return with(seat, stage, tick, true, place, routeRevision, Optional.empty()); }
    /** The bed or seat turned out to be taken, gone or out of reach. */
    public HouseholdRest onTheSpot(SurfaceAnchor here, long tick) {
        if (!seatSettled()) throw new IllegalArgumentException("an occupied place is left before another is chosen");
        return with(Optional.empty(), stage, tick, false, here, Math.incrementExact(routeRevision), Optional.empty());
    }
    public HouseholdRest occupying(SeatUse next, long tick) {
        if (seat.isEmpty() || !seat.orElseThrow().place().equals(next.place())) throw new IllegalArgumentException("a rest cannot change places by a receipt");
        boolean lay = seat.orElseThrow().phase() != SeatUse.Phase.SEATED && next.phase() == SeatUse.Phase.SEATED;
        return with(Optional.of(next), stage, lay && !settled ? tick : phaseAt, settled || lay && stage == SettlementActivityState.Stage.ACTIVE, place, routeRevision, release);
    }
    public HouseholdRest rising(long tick) { return with(seat, SettlementActivityState.Stage.CLEARING, tick, false, place, routeRevision, Optional.empty()); }
    public HouseholdRest releasing(ResidentAuthorityChange.Release request, long tick) {
        return with(seat, SettlementActivityState.Stage.RELEASING, tick, false, place, routeRevision, Optional.of(request));
    }
    private HouseholdRest with(Optional<SeatUse> seat, SettlementActivityState.Stage stage, long tick, boolean settled, SurfaceAnchor place,
            long route, Optional<ResidentAuthorityChange.Release> release) {
        return new HouseholdRest(admission, seat, stage, tick, settled, place, route, release);
    }
}
