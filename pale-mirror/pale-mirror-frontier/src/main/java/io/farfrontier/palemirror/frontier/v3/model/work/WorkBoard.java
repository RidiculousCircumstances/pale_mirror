package io.farfrontier.palemirror.frontier.v3.model.work;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ResidentWorkKind;
import java.util.*;

/** The settlement's list of open work and the only rule that matches it with residents.
 * Order: urgency, free residents before working ones, the resident's priority for that kind, walking time, skill.
 * The result does not depend on the order in which offers or residents were declared. */
public final class WorkBoard {
    private WorkBoard() { }

    /** A reserved share. Other residents no longer see these portions. */
    public record Assignment(SubjectId resident, WorkOffer offer, int portions, WorkOffer.Urgency urgency) { }

    private record Match(WorkCandidate worker, WorkOffer offer, WorkOffer.Urgency urgency, long approach) { }

    private static final Comparator<Match> ORDER = Comparator.comparing(Match::urgency)
            .thenComparing(match -> match.worker().engaged().isPresent())
            .thenComparingInt(match -> match.worker().priorities().get(match.offer().kind()))
            .thenComparingLong(Match::approach)
            .thenComparing(Comparator.comparingInt((Match match) -> match.worker().skills().get(match.offer().capability())).reversed())
            .thenComparing(match -> match.offer().id())
            .thenComparing(match -> match.worker().resident());

    public static List<Assignment> assign(Collection<WorkOffer> offers, Collection<WorkCandidate> residents, long tick, WorkRules rules) {
        return assign(offers, residents, tick, rules, Map.of());
    }

    /** Places limit how many residents one kind of work may still take. A kind without an entry has no limit. */
    public static List<Assignment> assign(Collection<WorkOffer> offers, Collection<WorkCandidate> residents, long tick, WorkRules rules,
            Map<ResidentWorkKind, Integer> places) {
        var open = new HashMap<SubjectId, WorkOffer>();
        for (var offer : offers)
            if (open.put(offer.id(), offer) != null) throw new IllegalArgumentException("open work declared twice: " + offer.id().value());
        if (residents.stream().map(WorkCandidate::resident).distinct().count() != residents.size())
            throw new IllegalArgumentException("a resident offered twice for work");
        var matches = new ArrayList<Match>();
        for (var offer : offers) {
            var urgency = offer.urgency(tick, rules);
            for (var worker : residents)
                if (worker.able(offer) && worker.engaged().filter(current -> urgency.compareTo(current) >= 0).isEmpty())
                    matches.add(new Match(worker, offer, urgency, worker.approachTicks(offer)));
        }
        matches.sort(ORDER);
        var taken = new HashSet<SubjectId>();
        var free = new HashMap<>(places);
        var result = new ArrayList<Assignment>();
        for (var match : matches) {
            var left = open.get(match.offer().id());
            var kind = match.offer().kind();
            if (left == null || free.getOrDefault(kind, 1) <= 0 || !taken.add(match.worker().resident())) continue;
            free.computeIfPresent(kind, (ignored, count) -> count - 1);
            result.add(new Assignment(match.worker().resident(), match.offer(), left.share(), match.urgency()));
            if (left.share() == left.portions()) open.remove(left.id());
            else open.put(left.id(), left.without(left.share()));
        }
        return List.copyOf(result);
    }
}
