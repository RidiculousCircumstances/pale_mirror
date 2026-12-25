package io.farfrontier.palemirror.frontier.v3.model.group;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianRouteReceipt;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** A domain roster and coordinated journey, not another execution/body/resource registry. */
public record UnitGroup(SubjectId id, Mission mission, List<Member> members, Formation formation,
                        Phase phase, long revision, long goalOrdinal, Optional<Journey> journey) {
    public static final int MAX_MEMBERS = 32;
    public enum MissionKind { TRANSPORT }
    public enum Role { CARRIER, ESCORT, GUIDE }
    public enum Formation { COLUMN }
    public enum Phase { READY, TRAVELLING, AT_GOAL, CLOSED, PAUSED }
    public record Mission(MissionKind kind, SubjectId id) {
        public Mission { Objects.requireNonNull(kind); Objects.requireNonNull(id); }
    }
    public record Member(SubjectId actorId, Role role, ActorActivityKind activityKind, SubjectId activityOwnerId) {
        public Member {
            Objects.requireNonNull(actorId); Objects.requireNonNull(role);
            Objects.requireNonNull(activityKind); Objects.requireNonNull(activityOwnerId);
        }
    }
    public record Journey(SurfaceAnchor destination, List<SurfaceAnchor> route, int cursor,
                          Map<SubjectId, SurfaceAnchor> stations,
                          Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor> corridor) {
        public Journey(SurfaceAnchor destination, List<SurfaceAnchor> route, int cursor, Map<SubjectId, SurfaceAnchor> stations) {
            this(destination, route, cursor, stations, Optional.empty());
        }
        public static Journey geographic(SurfaceAnchor destination,
                io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor corridor, Map<SubjectId, SurfaceAnchor> stations) {
            return new Journey(destination, List.of(), 0, stations, Optional.of(corridor));
        }
        public boolean terminal() { return corridor.isPresent() || cursor == route.size() - 1 && route.getLast().equals(destination); }
        public int waypointCount() { return corridor.map(value -> value.points().size()).orElseGet(route::size); }
        public Journey {
            Objects.requireNonNull(destination); route = List.copyOf(route); stations = Map.copyOf(stations); Objects.requireNonNull(corridor);
            if (corridor.isPresent() && (!route.isEmpty() || cursor != 0)) throw new IllegalArgumentException("forecast corridor cannot masquerade as a supported cell path");
            if (route.size() > 1) new PedestrianRouteReceipt(route);
            if (corridor.isEmpty() && (route.isEmpty() || cursor < 0 || cursor >= route.size()) || stations.isEmpty()
                    || stations.values().stream().distinct().count() != stations.size())
                throw new IllegalArgumentException("group journey needs a bounded route and distinct current stations");
        }
    }
    public UnitGroup {
        Objects.requireNonNull(id); Objects.requireNonNull(mission); Objects.requireNonNull(formation);
        Objects.requireNonNull(phase); journey = Objects.requireNonNull(journey); members = List.copyOf(members);
        if (members.isEmpty() || members.size() > MAX_MEMBERS || revision < 1 || goalOrdinal < 0
                || phase == Phase.READY && goalOrdinal != 0 || phase != Phase.READY && phase != Phase.CLOSED && goalOrdinal == 0
                || members.stream().map(Member::actorId).distinct().count() != members.size()
                || (phase == Phase.TRAVELLING) != journey.isPresent()
                || journey.isPresent() && !members.stream().map(Member::actorId).collect(java.util.stream.Collectors.toUnmodifiableSet())
                    .containsAll(journey.orElseThrow().stations().keySet()))
            throw new IllegalArgumentException("group requires exact distinct roster, mission and legal journey phase");
    }
    public Member member(SubjectId actor) {
        return members.stream().filter(value -> value.actorId().equals(actor)).findFirst().orElseThrow(
                () -> new IllegalArgumentException("actor is outside the declared group roster"));
    }
    public UnitGroup start(long ordinal, Journey next) {
        boolean continuation = phase == Phase.TRAVELLING && ordinal == goalOrdinal
                && next.destination().equals(journey.orElseThrow().destination());
        if (phase == Phase.CLOSED || !continuation && (phase == Phase.TRAVELLING || ordinal <= goalOrdinal))
            throw new IllegalArgumentException("group cannot overwrite an active or obsolete goal");
        return new UnitGroup(id, mission, members, formation, Phase.TRAVELLING, revision + 1, ordinal, Optional.of(next));
    }
    public UnitGroup arrived() {
        if (phase != Phase.TRAVELLING || !journey.orElseThrow().terminal())
            throw new IllegalArgumentException("group checkpoint is not its semantic destination");
        return new UnitGroup(id, mission, members, formation, Phase.AT_GOAL, revision + 1, goalOrdinal, Optional.empty());
    }
    public UnitGroup close() {
        if (phase == Phase.CLOSED || phase == Phase.TRAVELLING) throw new IllegalArgumentException("group must release its journey before closing");
        return new UnitGroup(id, mission, members, formation, Phase.CLOSED, revision + 1, goalOrdinal, Optional.empty());
    }
    public UnitGroup stopJourney() {
        if (phase != Phase.TRAVELLING) throw new IllegalArgumentException("only an active journey can acknowledge cancellation");
        return new UnitGroup(id, mission, members, formation, Phase.PAUSED, revision + 1, goalOrdinal, Optional.empty());
    }
}
