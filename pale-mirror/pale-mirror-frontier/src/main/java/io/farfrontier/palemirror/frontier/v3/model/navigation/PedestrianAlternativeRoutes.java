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
    private record Group<T>(List<SurfaceAnchor> targets, Function<SurfaceAnchor, T> selected) { }

    private final List<T> alternatives;
    private final Function<T, List<SurfaceAnchor>> describeContacts;
    private final int window;
    private final boolean sharedSearch;
    private final java.util.function.ToIntFunction<SurfaceAnchor> queryFamily;
    private final List<List<SurfaceAnchor>> catalog = new ArrayList<>();
    private final List<Group<T>> groups = new ArrayList<>();
    private final Map<SurfaceAnchor, T> sharedContacts = new LinkedHashMap<>();
    private PedestrianRouteCandidates<Group<T>> routes;
    private PedestrianContactSet contacts;
    private int next;
    private boolean selectionTurn, exhausted, refreshPending;
    private List<Group<T>> prefixes;
    private final Map<Integer, Map<SurfaceAnchor, T>> mergedFamilies = new LinkedHashMap<>();
    private int mergingGroup, mergingContact;
    private boolean sharedCatalogReady;
    private int metadataPass;

    public PedestrianAlternativeRoutes(List<T> alternatives, Function<T, List<SurfaceAnchor>> describeContacts, int window) {
        this(alternatives, describeContacts, window, false, ignored -> 0);
    }

    /** Equally eligible endpoints may share a search whose result names the chosen contact. */
    public static <T> PedestrianAlternativeRoutes<T> sharedSearch(List<T> alternatives,
            Function<T, List<SurfaceAnchor>> describeContacts, int window) {
        return new PedestrianAlternativeRoutes<>(alternatives, describeContacts, window, true, ignored -> 0);
    }

    /** Different preparation backends share candidates, not a fictitious cell-route proof. */
    public static <T> PedestrianAlternativeRoutes<T> sharedSearch(List<T> alternatives,
            Function<T, List<SurfaceAnchor>> describeContacts, int window, java.util.function.ToIntFunction<SurfaceAnchor> queryFamily) {
        return new PedestrianAlternativeRoutes<>(alternatives, describeContacts, window, true, queryFamily);
    }
    private PedestrianAlternativeRoutes(List<T> alternatives, Function<T, List<SurfaceAnchor>> describeContacts,
            int window, boolean sharedSearch, java.util.function.ToIntFunction<SurfaceAnchor> queryFamily) {
        this.alternatives = List.copyOf(alternatives);
        this.describeContacts = describeContacts;
        this.window = window;
        this.sharedSearch = sharedSearch; this.queryFamily = Objects.requireNonNull(queryFamily);
        routes = new PedestrianRouteCandidates<>(0, window);
    }

    /** A finite metadata pass is complete even while its route work waits.
     * This grants no path, failure or resource permission. */
    public boolean contactsPrepared() {
        return next == alternatives.size() && contacts == null && (!sharedSearch || sharedCatalogReady);
    }

    public boolean exhausted() { return exhausted; }
    public record Discovery(int described, int alternatives, int pass, boolean sharedCatalogReady, boolean refreshPending) { }
    public Discovery discovery() { return new Discovery(next, alternatives.size(), metadataPass, sharedCatalogReady, refreshPending); }
    public PedestrianRouteCandidates.Progress progress() {
        return groups.isEmpty() && next < alternatives.size()
                ? new PedestrianRouteCandidates.Progress(next, next, 0, 0, "PREPARING_CONTACTS", "") : routes.progress();
    }

    public void refreshDescriptions() {
        // A publication rebases route requests, not the finite metadata cursor.
        // Repeated observations must not prevent a large contact set from ever
        // reaching its first query. Old contacts are proposals: select rechecks
        // them against the current predicate before issuing a current request.
        routes.reconsiderDescriptions();
        refreshPending = true;
        exhausted = false;
    }

    private void restartMetadata() {
        metadataPass++;
        groups.clear();
        sharedContacts.clear();
        routes = new PedestrianRouteCandidates<>(0, window);
        contacts = null;
        next = 0;
        selectionTurn = exhausted = refreshPending = false;
        prefixes = null; mergedFamilies.clear(); mergingGroup = mergingContact = 0; sharedCatalogReady = false;
    }

    public Optional<Optional<PedestrianRouteCandidates.Selected<T>>> advance(BiFunction<SurfaceAnchor, List<SurfaceAnchor>, PedestrianRouteRequest> request,
            SurfaceAnchor start, Predicate<SurfaceAnchor> eligible, PreparationSliceBudget budget) {
        return advance(request, start, eligible, budget, (at, targets) -> Optional.empty());
    }
    /** A proposal names a checked metadata contact, never an executed or prepared cell path. */
    public Optional<Optional<PedestrianRouteCandidates.Selected<T>>> advance(BiFunction<SurfaceAnchor, List<SurfaceAnchor>, PedestrianRouteRequest> request,
            SurfaceAnchor start, Predicate<SurfaceAnchor> eligible, PreparationSliceBudget budget,
            BiFunction<SurfaceAnchor, List<SurfaceAnchor>, Optional<SurfaceAnchor>> proposal) {
        while (budget.hasCapacity()) {
            boolean complete = next == alternatives.size();
            if (complete || (selectionTurn && !groups.isEmpty())) {
                if (complete && sharedSearch && !sharedCatalogReady && prefixes == null && !groups.isEmpty()) {
                    var ready = PedestrianRoutePlanning.prefetchWhileRunnable(() -> select(request, start, eligible, budget, proposal));
                    if (ready.flatMap(value -> value).isPresent()) return ready;
                }
                if (complete && !finishSharedCatalog(budget)) return Optional.empty();
                selectionTurn = false;
                var selected = complete ? select(request, start, eligible, budget, proposal)
                        : PedestrianRoutePlanning.prefetchWhileRunnable(() -> select(request, start, eligible, budget, proposal));
                if (complete && selected.isPresent() && selected.orElseThrow().isEmpty() && refreshPending) {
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

    /** Early prefixes may start a ready visit while metadata is still being
     * gathered. Once it is complete, a pending prefix must not monopolize the
     * acquired window and hide uncomputed later alternatives. Reuse the same
     * to-any backend with full bounded cohorts of equally eligible contacts. */
    private boolean finishSharedCatalog(PreparationSliceBudget budget) {
        if (!sharedSearch || sharedCatalogReady) return true;
        if (prefixes == null) {
            addSharedGroup();
            prefixes = List.copyOf(groups); groups.clear();
            routes = new PedestrianRouteCandidates<>(0, window);
            PedestrianRoutePlanning.retireCompletedReadPhase();
        }
        while (mergingGroup < prefixes.size()) {
            var group = prefixes.get(mergingGroup);
            if (mergingContact == group.targets().size()) { mergingGroup++; mergingContact = 0; continue; }
            if (!budget.tryAcquire()) return false;
            var contact = group.targets().get(mergingContact++);
            var family = mergedFamilies.computeIfAbsent(queryFamily.applyAsInt(contact), ignored -> new LinkedHashMap<>());
            family.putIfAbsent(contact, group.selected().apply(contact));
            if (family.size() == PedestrianRouteRequest.MAX_TARGETS) { addSharedFamily(family); family.clear(); }
        }
        while (!mergedFamilies.isEmpty()) {
            if (!budget.tryAcquire()) return false;
            var entry = mergedFamilies.entrySet().iterator().next();
            if (!entry.getValue().isEmpty()) addSharedFamily(entry.getValue());
            mergedFamilies.remove(entry.getKey());
        }
        prefixes = null; sharedCatalogReady = true;
        return true;
    }

    private void addSharedGroup() {
        if (sharedContacts.isEmpty()) return;
        var families = new LinkedHashMap<Integer, Map<SurfaceAnchor, T>>();
        sharedContacts.forEach((contact, value) -> families.computeIfAbsent(queryFamily.applyAsInt(contact), ignored -> new LinkedHashMap<>()).put(contact, value));
        families.values().forEach(this::addSharedFamily);
        sharedContacts.clear();
    }

    private void addSharedFamily(Map<SurfaceAnchor, T> family) {
        var selected = Map.copyOf(family);
        groups.add(new Group<>(List.copyOf(family.keySet()), contact ->
                Objects.requireNonNull(selected.get(contact), "preparation chose a foreign contact")));
        routes.extendTo(groups.size());
    }

    private Optional<Optional<PedestrianRouteCandidates.Selected<T>>> select(BiFunction<SurfaceAnchor, List<SurfaceAnchor>, PedestrianRouteRequest> request,
            SurfaceAnchor start, Predicate<SurfaceAnchor> eligible, PreparationSliceBudget budget,
            BiFunction<SurfaceAnchor, List<SurfaceAnchor>, Optional<SurfaceAnchor>> proposal) {
        try { return routes.advance(index -> {
            var group = groups.get(Math.toIntExact(index));
            var current = group.targets().stream().filter(eligible).toList();
            return current.isEmpty() ? Optional.empty()
                    : Optional.of(new PedestrianRouteCandidates.Choice<>(group, request.apply(start, current), proposal.apply(start, current)));
        }, budget).map(result -> result.map(choice ->
                new PedestrianRouteCandidates.Selected<>(choice.value().selected().apply(choice.proposedContact().orElseGet(() ->
                        choice.route().destination().orElseThrow())), choice.proof(), choice.proposedContact()))); }
        catch (KnownPedestrianNavigation.RouteUnavailable wait) {
            // Another backend can suspend metadata discovery before this
            // cursor reaches awaitRound. Keep native dependencies acquired in
            // the same pass observable so either backend can resume selection.
            routes.prefetchPending();
            throw wait;
        }
    }
}
