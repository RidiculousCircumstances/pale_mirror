package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.navigation.LocomotionMode;
import io.farfrontier.palemirror.frontier.v3.model.work.*;
import java.util.*;

/** Staffing under the common work rule. Every trade states how many hands it needs and where its open work lies;
 * one board then matches all of it with all free residents at once. People who are at work keep their appointment.
 * The result is the same permission that the per-trade allocator produces, so job admission stays unchanged. */
final class SettlementWorkChoice {
    private final FrontierRuleset rules;
    private final WorkRules choice;
    private final long tick;
    private final SurfaceAnchor home;
    private final List<WorkOffer> offers = new ArrayList<>();
    private final Map<ResidentWorkKind, OptionalLong> dates = new EnumMap<>(ResidentWorkKind.class);
    private Optional<RawSupplyDates> supplies = Optional.empty();

    SettlementWorkChoice(FrontierRuleset rules, SurfaceAnchor home, long tick) {
        this.rules = rules;
        this.choice = rules.labour().commonWork().orElseThrow();
        this.home = home;
        this.tick = tick;
    }

    /** Work that already stops somebody, for example a supplied station without its master. */
    OptionalLong now() { return OptionalLong.of(tick); }
    /** Accepted work of the current plan with no closer date. */
    OptionalLong planned() { return OptionalLong.of(Math.addExact(tick, choice.urgentTicks() + 1)); }

    void dateRawWork(RawSupplyDates supplies) { this.supplies = Optional.of(supplies); }
    /** Accepted work on this raw material, or an earlier day when its stock runs out before that. */
    OptionalLong planned(Collection<String> items) {
        long latest = planned().getAsLong();
        return OptionalLong.of(supplies.map(value -> items.stream().flatMapToLong(item -> value.due(item).stream()).min().orElse(latest))
                .map(date -> Math.min(date, latest)).orElse(latest));
    }
    /** The day for all places of a trade, also for those that it does not describe one by one. */
    OptionalLong date(ResidentWorkKind kind, Collection<String> items) {
        dates.put(kind, planned(items));
        return dates.get(kind);
    }

    OptionalLong date(ResidentWorkKind kind) { return dates.getOrDefault(kind, planned()); }

    void open(String id, ResidentWorkKind kind, HumanCapability capability, SurfaceAnchor place, int portions, int share, OptionalLong neededBy) {
        offers.add(new WorkOffer(new SubjectId("open-work:" + kind.name().toLowerCase(Locale.ROOT) + "-" + offers.size() + "-" + id.replace(':', '-')),
                kind, capability, place, portions, Math.min(portions, share), Optional.empty(), neededBy, tick));
    }

    /** Cells that nobody works at. Harvest is limited to what the accepted plan still asks for. */
    void fields(CultivationOwnerState state, CultivationWorkload.ExecutionScope scope) {
        for (var field : new TreeMap<>(state.fields().declarations()).values()) {
            var cycle = state.fields().cycle(field.id());
            var occupied = scope.occupied().getOrDefault(field.id(), Set.of());
            int ripe = 0;
            int bare = 0;
            SurfaceAnchor place = null;
            for (var cell : cycle.layout().cells()) {
                if (occupied.contains(cell.id()) || state.fields().hasPendingCellMutation(field.id(), cell.id())
                        || !FieldWorkDemand.allowed(cycle, cell.id(), scope.permits(field.id(), cell.id()))) continue;
                if (cycle.cell(cell.id()).crop() == ResourceFieldCycle.Crop.MATURE) ripe++;
                else bare++;
                if (place == null) place = cell.workstation();
            }
            if (ripe > 0) open(field.id().value(), ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, place, ripe, choice.fieldShare(), planned(Set.of(field.kind().resourceKind())));
            if (bare > 0) open(field.id().value(), ResidentWorkKind.AGRICULTURE, HumanCapability.AGRICULTURE, place, bare, choice.fieldShare(), OptionalLong.empty());
        }
    }

    ResidentWorkPermissions assign(ResidentWorkPermissions old, List<SettlementStaffingPolicy.Worker> workers,
            List<SettlementStaffingPort.Demand> demands, Map<SubjectId, SurfaceAnchor> positions) {
        var people = workers.stream().sorted(Comparator.comparing(worker -> worker.resident().id())).toList();
        var rosters = new EnumMap<ResidentWorkKind, Map<SubjectId, Integer>>(ResidentWorkKind.class);
        var places = new EnumMap<ResidentWorkKind, Integer>(ResidentWorkKind.class);
        var appointed = new HashSet<SubjectId>();
        var moving = new HashMap<SubjectId, ResidentWorkKind>();
        for (var demand : demands) {
            var roster = new TreeMap<SubjectId, Integer>();
            // A job keeps its owner until the trade itself releases him or her, whatever the demand is now.
            for (var worker : people) {
                var id = worker.resident().id();
                boolean owns = demand.retainedWorkers().contains(id) || !worker.idle() && old.permits(demand.kind(), id);
                if (owns && !demand.yieldableOffers().contains(id)) {
                    roster.put(id, old.permits(demand.kind(), id) ? old.priority(demand.kind(), id) : demand.priority());
                    appointed.add(id);
                }
            }
            // Those on the way to the work stay with it while the trade still needs them, and yield only to urgent work.
            for (var id : new TreeSet<>(demand.yieldableOffers())) {
                if (roster.size() >= demand.targetWorkers()) break;
                roster.put(id, demand.priority());
                moving.put(id, demand.kind());
            }
            rosters.put(demand.kind(), roster);
            places.put(demand.kind(), Math.max(0, demand.targetWorkers() - (int) roster.keySet().stream()
                    .filter(id -> people.stream().anyMatch(worker -> worker.resident().id().equals(id) && !worker.away())).count()));
        }
        var candidates = new ArrayList<WorkCandidate>();
        for (var worker : people) {
            var person = worker.resident();
            if (!worker.alive() || !worker.local() || worker.away() || appointed.contains(person.id())) continue;
            var kind = Optional.ofNullable(moving.get(person.id()));
            if (kind.isEmpty() && !worker.idle() && demands.stream().noneMatch(demand -> demand.yieldableOffers().contains(person.id()))) continue;
            var priorities = new EnumMap<ResidentWorkKind, Integer>(ResidentWorkKind.class);
            var skills = new EnumMap<HumanCapability, Integer>(HumanCapability.class);
            for (var demand : demands) {
                skills.put(demand.capability(), person.capability(demand.capability()));
                if (demand.accepts(person.id()) && !kind.equals(Optional.of(demand.kind()))) priorities.put(demand.kind(), demand.priority());
            }
            candidates.add(new WorkCandidate(person.id(), positions.get(person.id()), priorities, skills, Optional.empty(),
                    kind.map(ignored -> WorkOffer.Urgency.DUE), ResidentWalkingPace.read(rules, person, LocomotionMode.WALK).blocksPerTick()));
        }
        // A trade may need more hands than it could describe as separate places, for example a second trip for the same load.
        for (var demand : demands) {
            int described = offers.stream().filter(offer -> offer.kind() == demand.kind()).mapToInt(offer -> Math.ceilDiv(offer.portions(), offer.share())).sum();
            int missing = places.get(demand.kind()) - described;
            if (missing > 0) {
                var known = offers.stream().filter(offer -> offer.kind() == demand.kind()).map(WorkOffer::place).findFirst().orElse(home);
                open("more", demand.kind(), demand.capability(), known, missing, 1, date(demand.kind()));
            }
        }
        for (var match : WorkBoard.assign(offers, candidates, tick, choice, places)) {
            Optional.ofNullable(moving.get(match.resident())).ifPresent(kind -> rosters.get(kind).remove(match.resident()));
            rosters.get(match.offer().kind()).put(match.resident(), demands.stream().filter(demand -> demand.kind() == match.offer().kind())
                    .findFirst().orElseThrow().priority());
        }
        var reserves = new EnumMap<ResidentWorkKind, Integer>(ResidentWorkKind.class);
        for (var demand : demands) {
            long local = people.stream().filter(worker -> worker.alive() && !worker.away() && rosters.get(demand.kind()).containsKey(worker.resident().id())).count();
            reserves.put(demand.kind(), (int) Math.min(demand.minimumLocalStaff(), local));
        }
        return new ResidentWorkPermissions(rosters, reserves);
    }
}
