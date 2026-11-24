package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.*;
import java.util.function.Function;

/** Fair contact enumeration across alternative endpoints. The existing route
 * selector owns waits and result validation; this is no executor or authority. */
public final class PedestrianAlternativeRoutes<T> {
    public record Contact<T>(T alternative, SurfaceAnchor station, int alternativeIndex, int contactIndex) { }
    private final List<T> alternatives;
    private final Function<T, List<SurfaceAnchor>> describeContacts;
    private final List<List<SurfaceAnchor>> contacts = new ArrayList<>();
    private final int window;
    private int maximumContacts;
    private PedestrianRouteCandidates<Contact<T>> routes;
    private boolean exhausted;

    public PedestrianAlternativeRoutes(List<T> alternatives, Function<T, List<SurfaceAnchor>> describeContacts, int window) {
        this.alternatives = List.copyOf(alternatives); this.describeContacts = Objects.requireNonNull(describeContacts);
        if (window < 1) throw new IllegalArgumentException("positive route lookahead required");
        this.window = window;
    }
    public boolean exhausted() { return exhausted; }
    public PedestrianRouteCandidates.Progress progress() {
        return routes == null ? new PedestrianRouteCandidates.Progress(0, 0, 0, 0, "PREPARING_CONTACTS", "") : routes.progress();
    }
    public void refreshDescriptions() { if (routes != null) routes.refreshDescriptions(); }

    public Optional<Optional<PedestrianRouteCandidates.Selected<Contact<T>>>> advance(
            Function<Contact<T>, Optional<PedestrianRouteRequest>> describe, PreparationSliceBudget budget) {
        // Finish the bounded metadata phase before offering stable indices.
        // An unprepared list must never look like a conclusively absent choice.
        while (contacts.size() < alternatives.size()) {
            if (!budget.tryAcquire()) return Optional.empty();
            var stations = List.copyOf(describeContacts.apply(alternatives.get(contacts.size())));
            contacts.add(stations); maximumContacts = Math.max(maximumContacts, stations.size());
        }
        if (routes == null) routes = new PedestrianRouteCandidates<>(Math.multiplyExact((long) alternatives.size(), maximumContacts), window);
        var selected = routes.advance(index -> {
            int alternative = (int) (index % alternatives.size()), contact = (int) (index / alternatives.size());
            var stations = contacts.get(alternative);
            if (contact >= stations.size()) return Optional.empty();
            var value = new Contact<>(alternatives.get(alternative), stations.get(contact), alternative, contact);
            return describe.apply(value).map(request -> new PedestrianRouteCandidates.Choice<>(value, request));
        }, budget);
        if (selected.isPresent() && selected.orElseThrow().isEmpty()) exhausted = true;
        return selected;
    }
}
