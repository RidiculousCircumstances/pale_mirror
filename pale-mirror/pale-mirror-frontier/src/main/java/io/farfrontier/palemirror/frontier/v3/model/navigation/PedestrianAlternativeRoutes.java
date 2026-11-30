package io.farfrontier.palemirror.frontier.v3.model.navigation;

import io.farfrontier.palemirror.frontier.v3.kernel.PreparationSliceBudget;
import io.farfrontier.palemirror.frontier.v3.model.SurfaceAnchor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/** Streams route demands over eligible contacts, keeping the exact selected endpoint. */
public final class PedestrianAlternativeRoutes<T> {
    private record Group<T>(List<SurfaceAnchor> targets, Function<PedestrianRouteResult, T> selected) { }

    private final List<T> alternatives;
    private final Function<T, List<SurfaceAnchor>> describeContacts;
    private final int window;
    private final boolean sharedSearch;
    private final List<List<SurfaceAnchor>> catalog = new ArrayList<>();
    private final List<Group<T>> groups = new ArrayList<>();
    private final Map<SurfaceAnchor, T> sharedContacts = new LinkedHashMap<>();
    private PedestrianRouteCandidates<Group<T>> routes;
    private PedestrianContactSet contacts;
    private int next;
    private boolean selectionTurn, exhausted, refreshPending;

    public PedestrianAlternativeRoutes(List<T> alternatives, Function<T, List<SurfaceAnchor>> describeContacts, int window) {
        this(alternatives, describeContacts, window, false);
    }

    /** Equally eligible endpoints may share a search whose result names the chosen contact. */
    public static <T> PedestrianAlternativeRoutes<T> sharedSearch(List<T> alternatives,
            Function<T, List<SurfaceAnchor>> describeContacts, int window) {
        return new PedestrianAlternativeRoutes<>(alternatives, describeContacts, window, true);
    }

    private PedestrianAlternativeRoutes(List<T> alternatives, Function<T, List<SurfaceAnchor>> describeContacts,
            int window, boolean sharedSearch) {
        this.alternatives = List.copyOf(alternatives);
        this.describeContacts = describeContacts;
        this.window = window;
        this.sharedSearch = sharedSearch;
        routes = new PedestrianRouteCandidates<>(0, window);
    }

    public boolean exhausted() { return exhausted; }
    public PedestrianRouteCandidates.Progress progress() {
        return groups.isEmpty() && next < alternatives.size()
                ? new PedestrianRouteCandidates.Progress(next, next, 0, 0, "PREPARING_CONTACTS", "") : routes.progress();
    }

    public void refreshDescriptions() {
        // A publication rebases route requests, not the finite metadata cursor.
        // Repeated observations must not prevent a large contact set from ever
        // reaching its first query. Old contacts are proposals: select rechecks
        // them against the current predicate before issuing a current request.
        routes.refreshDescriptions();
        refreshPending = true;
        exhausted = false;
    }

    private void restartMetadata() {
        groups.clear();
        sharedContacts.clear();
        routes = new PedestrianRouteCandidates<>(0, window);
        contacts = null;
        next = 0;
        selectionTurn = exhausted = refreshPending = false;
    }

    public Optional<Optional<PedestrianRouteCandidates.Selected<T>>> advance(BiFunction<SurfaceAnchor, List<SurfaceAnchor>, PedestrianRouteRequest> request,
            SurfaceAnchor start, Predicate<SurfaceAnchor> eligible, PreparationSliceBudget budget) {
        while (budget.hasCapacity()) {
            boolean complete = next == alternatives.size();
            if (complete || (selectionTurn && !groups.isEmpty())) {
                if (complete) addSharedGroup();
                selectionTurn = false;
                var selected = complete ? select(request, start, eligible, budget)
                        : PedestrianRoutePlanning.prefetchWhileRunnable(() -> select(request, start, eligible, budget));
                if (complete && selected.flatMap(result -> result).isEmpty() && refreshPending) {
                    // Previously rejected contacts may have opened. Finish the
                    // current scan first, then reconsider them in one new pass.
                    restartMetadata();
                    return Optional.empty();
                }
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
            addContacts(alternatives.get(next), contacts.targets());
            next++;
            // Publish a bounded prefix before inspecting the rest of a large
            // catalogue. Pending searches do not suppress discovery of later
            // alternatives; a ready prefix may already start the real visit.
            if (sharedSearch && next % window == 0) addSharedGroup();
            contacts = null;
            selectionTurn = true;
        }
        routes.prefetchPending();
        return Optional.empty();
    }

    private void addContacts(T alternative, List<SurfaceAnchor> targets) {
        if (sharedSearch) {
            for (var point : targets) {
                sharedContacts.putIfAbsent(point, alternative);
                if (sharedContacts.size() == PedestrianRouteRequest.MAX_TARGETS) addSharedGroup();
            }
            return;
        }
        for (int offset = 0; offset < targets.size(); offset += PedestrianRouteRequest.MAX_TARGETS) {
            groups.add(new Group<>(targets.subList(offset, Math.min(targets.size(), offset + PedestrianRouteRequest.MAX_TARGETS)),
                    ignored -> alternative));
        }
        routes.extendTo(groups.size());
    }

    private void addSharedGroup() {
        if (sharedContacts.isEmpty()) return;
        var selected = Map.copyOf(sharedContacts);
        groups.add(new Group<>(List.copyOf(sharedContacts.keySet()), route ->
                Objects.requireNonNull(selected.get(route.destination().orElseThrow()), "route chose a foreign contact")));
        sharedContacts.clear();
        routes.extendTo(groups.size());
    }

    private Optional<Optional<PedestrianRouteCandidates.Selected<T>>> select(BiFunction<SurfaceAnchor, List<SurfaceAnchor>, PedestrianRouteRequest> request,
            SurfaceAnchor start, Predicate<SurfaceAnchor> eligible, PreparationSliceBudget budget) {
        return routes.advance(index -> {
            var group = groups.get(Math.toIntExact(index));
            var current = group.targets().stream().filter(eligible).toList();
            return current.isEmpty() ? Optional.empty()
                    : Optional.of(new PedestrianRouteCandidates.Choice<>(group, request.apply(start, current)));
        }, budget).map(result -> result.map(choice ->
                new PedestrianRouteCandidates.Selected<>(choice.value().selected().apply(choice.route()), choice.route())));
    }
}
