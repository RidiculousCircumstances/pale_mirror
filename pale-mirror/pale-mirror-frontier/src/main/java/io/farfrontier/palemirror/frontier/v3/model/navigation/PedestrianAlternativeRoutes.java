package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/** Streams one route demand per group of interchangeable contacts of an endpoint. */
public final class PedestrianAlternativeRoutes<T> {
    private record Group<T>(T alternative, List<SurfaceAnchor> targets) { }

    private final List<T> alternatives;
    private final Function<T, List<SurfaceAnchor>> describeContacts;
    private final int window;
    private final List<List<SurfaceAnchor>> catalog = new ArrayList<>();
    private final List<Group<T>> groups = new ArrayList<>();
    private PedestrianRouteCandidates<T> routes;
    private PedestrianContactSet contacts;
    private int next;
    private boolean selectionTurn, exhausted;

    public PedestrianAlternativeRoutes(List<T> alternatives, Function<T, List<SurfaceAnchor>> describeContacts, int window) {
        this.alternatives = List.copyOf(alternatives);
        this.describeContacts = describeContacts;
        this.window = window;
        routes = new PedestrianRouteCandidates<>(0, window);
    }

    public boolean exhausted() { return exhausted; }
    public PedestrianRouteCandidates.Progress progress() {
        return groups.isEmpty() && next < alternatives.size()
                ? new PedestrianRouteCandidates.Progress(next, next, 0, 0, "PREPARING_CONTACTS", "") : routes.progress();
    }

    public void refreshDescriptions() {
        groups.clear();
        routes = new PedestrianRouteCandidates<>(0, window);
        contacts = null;
        next = 0;
        selectionTurn = exhausted = false;
    }

    public Optional<Optional<PedestrianRouteCandidates.Selected<T>>> advance(BiFunction<SurfaceAnchor, List<SurfaceAnchor>, PedestrianRouteRequest> request,
            SurfaceAnchor start, Predicate<SurfaceAnchor> eligible, PreparationSliceBudget budget) {
        while (budget.hasCapacity()) {
            boolean complete = next == alternatives.size();
            if (complete || (selectionTurn && !groups.isEmpty())) {
                selectionTurn = false;
                var selected = complete ? select(request, start, budget)
                        : PedestrianRoutePlanning.prefetchWhileRunnable(() -> select(request, start, budget));
                if (complete || selected.flatMap(result -> result).isPresent()) {
                    exhausted = selected.isPresent() && selected.orElseThrow().isEmpty();
                    return selected;
                }
            }
            if (contacts == null) {
                if (!budget.tryAcquire()) break;
                if (next == catalog.size()) catalog.add(List.copyOf(describeContacts.apply(alternatives.get(next))));
                contacts = new PedestrianContactSet(catalog.get(next));
            }
            if (!contacts.advance(eligible, budget)) break;
            var targets = contacts.targets();
            for (int offset = 0; offset < targets.size(); offset += PedestrianRouteRequest.MAX_TARGETS) {
                groups.add(new Group<>(alternatives.get(next),
                        targets.subList(offset, Math.min(targets.size(), offset + PedestrianRouteRequest.MAX_TARGETS))));
            }
            routes.extendTo(groups.size());
            next++;
            contacts = null;
            selectionTurn = true;
        }
        routes.prefetchPending();
        return Optional.empty();
    }

    private Optional<Optional<PedestrianRouteCandidates.Selected<T>>> select(BiFunction<SurfaceAnchor, List<SurfaceAnchor>, PedestrianRouteRequest> request,
            SurfaceAnchor start, PreparationSliceBudget budget) {
        return routes.advance(index -> {
            var group = groups.get(Math.toIntExact(index));
            return Optional.of(new PedestrianRouteCandidates.Choice<>(group.alternative(),
                    request.apply(start, group.targets())));
        }, budget);
    }
}
