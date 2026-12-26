package io.farfrontier.palemirror.frontier.v3.model.work;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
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
        var result = new ArrayList<Assignment>();
        for (var match : matches) {
            var left = open.get(match.offer().id());
            if (left == null || !taken.add(match.worker().resident())) continue;
            result.add(new Assignment(match.worker().resident(), match.offer(), left.share(), match.urgency()));
            if (left.share() == left.portions()) open.remove(left.id());
            else open.put(left.id(), left.without(left.share()));
        }
        return List.copyOf(result);
    }
}
