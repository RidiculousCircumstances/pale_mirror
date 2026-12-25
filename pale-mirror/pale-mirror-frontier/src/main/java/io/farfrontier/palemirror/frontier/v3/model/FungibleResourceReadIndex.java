package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Disposable queries of the sole immutable ledger; never allocation or custody authority. */
final class FungibleResourceReadIndex {
    private record Balance(SubjectId owner, String kind) { }
    private record Quantities(int held, int available) {
        private static final Quantities ZERO = new Quantities(0, 0);
    }
    record Available(Map<Balance, Quantities> quantities) {
        Map<SubjectId, Map<String, Integer>> unclaimed() {
            var result = new HashMap<SubjectId, Map<String, Integer>>();
            quantities.forEach((key, value) -> result.computeIfAbsent(key.owner(), ignored -> new HashMap<>())
                    .put(key.kind(), value.available()));
            result.replaceAll((owner, values) -> Map.copyOf(values)); return Map.copyOf(result);
        }
    }
    private record StockAccount(CustodyAccount account, Available available) { }
    private static final ImmutableGroupView<SubjectId, StockAccount, SubjectId> STOCK_ACCOUNTS = new ImmutableGroupView<>();
    private static final ImmutableNestedMapView<SubjectId, List<StockAccount>, SubjectId, Available> STOCK_BALANCES =
            new ImmutableNestedMapView<>(FungibleResourceLedger.MAX_ACCOUNTS, FungibleResourceLedger.MAX_ACCOUNTS);
    private static final ImmutableReferenceIndex.Source<FungibleResourceLedger, SubjectId, ResourceLot> LOTS =
            new ImmutableReferenceIndex.Source<>(FungibleResourceLedger::lots);
    private static final ImmutableReferenceIndex.Source<FungibleResourceLedger, SubjectId, ClaimAllocation> CLAIMS =
            new ImmutableReferenceIndex.Source<>(FungibleResourceLedger::claims);
    private static final ImmutableReadProjection<FungibleResourceLedger, SubjectId, CustodyAccount, StockAccount> STOCKS =
            new ImmutableReadProjection<>(FungibleResourceLedger.MAX_ACCOUNTS,
                    FungibleResourceLedger.MAX_LOTS + FungibleResourceLedger.MAX_CLAIMS, List.of(LOTS, CLAIMS),
                    (ledger, account) -> {
                        var reads = new ArrayList<ImmutableReferenceIndex.Read<FungibleResourceLedger>>();
                        account.lotQuantities().keySet().forEach(id -> reads.add(LOTS.at(id)));
                        account.claimQuantities().keySet().forEach(id -> reads.add(CLAIMS.at(id))); return reads;
                    }, (ledger, account) -> new StockAccount(account, new Available(balances(ledger, account))));
    /** Container-addressed absence and amounts, shared by inventory consumers.
     * Lot title/quality and claims update only their declared account readers. */
    static Map<SubjectId, Available> stockAvailability(FungibleResourceLedger ledger) {
        var accounts = STOCKS.project(STOCKS, ledger.accounts(), ledger);
        var groups = STOCK_ACCOUNTS.groupedRows(STOCK_ACCOUNTS, accounts, row ->
                row.account().custody() instanceof ResourceCustody.Container holder && holder.section().equals(ContainerSectionId.STOCK)
                        ? Set.of(holder.containerId()) : Set.of());
        return STOCK_BALANCES.project(STOCK_BALANCES, groups, rows -> {
            var combined = new HashMap<Balance, Quantities>();
            for (var row : rows) row.available().quantities().forEach((key, value) -> combined.merge(key, value,
                    (left, right) -> new Quantities(Math.addExact(left.held(), right.held()), Math.addExact(left.available(), right.available()))));
            var holder = (ResourceCustody.Container) rows.getFirst().account().custody();
            return Map.of(holder.containerId(), new Available(Map.copyOf(combined)));
        });
    }

    private record Image(Map<SubjectId, ResourceLot> lots, Map<SubjectId, ClaimAllocation> claims,
                         Map<SubjectId, CustodyAccount> accounts,
                         Map<SubjectId, Available> available) { }
    private sealed interface Query permits HolderQuery, ContainerQuery, ActorQuery, GroundQuery { }
    private record HolderQuery(ResourceCustody custody) implements Query { }
    private record ContainerQuery(SubjectId container) implements Query { }
    private record ActorQuery(SubjectId actor) implements Query { }
    private enum GroundQuery implements Query { INSTANCE }
    // A computing thread serves many independent resource owners. Retain one
    // current image per live registry, not one image that thrashes between homes.
    // Values contain raw rows only, never their ledger/weak scope key.
    private static final ThreadLocal<Map<Object, ImmutableGroupView<SubjectId, CustodyAccount, Query>>> CUSTODIES =
            ThreadLocal.withInitial(WeakHashMap::new);
    private static final ThreadLocal<Map<Object, Image>> CURRENT = ThreadLocal.withInitial(WeakHashMap::new);
    private FungibleResourceReadIndex() { }

    static int available(FungibleResourceLedger ledger, SubjectId account, SubjectId owner, String kind) {
        return quantities(ledger, account, owner, kind).available();
    }
    static int held(FungibleResourceLedger ledger, SubjectId account, SubjectId owner, String kind) {
        return quantities(ledger, account, owner, kind).held();
    }
    private static Quantities quantities(FungibleResourceLedger ledger, SubjectId account, SubjectId owner, String kind) {
        Objects.requireNonNull(owner, "resource economic owner"); Objects.requireNonNull(kind, "resource item kind");
        if (!ledger.accounts().containsKey(Objects.requireNonNull(account, "custody account")))
            throw new IllegalArgumentException("unknown custody account");
        var row = ledger.accounts().get(account);
        var image = image(ledger); var views = image.available();
        // Every changed account or referenced lot/claim retires its derived
        // balance at image advancement. Unrelated world churn cannot require
        // another complete dependency vector for this unchanged account.
        var available = views.computeIfAbsent(account, ignored -> new Available(balances(ledger, row)));
        return available.quantities().getOrDefault(new Balance(owner, kind), Quantities.ZERO);
    }

    static Optional<CustodyAccount> container(FungibleResourceLedger ledger, SubjectId container) {
        return container(ledger, container, ContainerSectionId.STOCK);
    }

    static Optional<CustodyAccount> container(FungibleResourceLedger ledger, SubjectId container, ContainerSectionId section) {
        var rows = at(ledger, new HolderQuery(new ResourceCustody.Container(Objects.requireNonNull(container), Objects.requireNonNull(section))));
        if (rows.size() > 1) throw new IllegalArgumentException("single-account container query is ambiguous");
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    /** All retained accounts, not a first-account shortcut for physical capacity. */
    static List<CustodyAccount> containerAccounts(FungibleResourceLedger ledger, SubjectId container) {
        return sorted(at(ledger, new ContainerQuery(Objects.requireNonNull(container))));
    }

    static boolean carriesClaim(FungibleResourceLedger ledger, ResourceCustody holder) {
        return at(ledger, new HolderQuery(Objects.requireNonNull(holder))).stream().anyMatch(account -> !account.claimQuantities().isEmpty());
    }
    static List<CustodyAccount> accountsAt(FungibleResourceLedger ledger, ResourceCustody holder) {
        return at(ledger, new HolderQuery(Objects.requireNonNull(holder)), true);
    }
    static List<CustodyAccount> actorAccounts(FungibleResourceLedger ledger, SubjectId actor) {
        return sorted(at(ledger, new ActorQuery(Objects.requireNonNull(actor))));
    }
    static List<CustodyAccount> groundAccounts(FungibleResourceLedger ledger) {
        return sorted(at(ledger, GroundQuery.INSTANCE));
    }
    private record GroundOwners(CustodyAccount account, Set<SubjectId> owners) { }
    private static final ImmutableReadProjection<FungibleResourceLedger, SubjectId, CustodyAccount, GroundOwners> GROUND_OWNERS =
            new ImmutableReadProjection<>(FungibleResourceLedger.MAX_ACCOUNTS, FungibleResourceLedger.MAX_LOTS + FungibleResourceLedger.MAX_ACCOUNTS,
                    List.of(LOTS), (ledger, account) -> account.custody() instanceof ResourceCustody.Ground
                            ? account.lotQuantities().keySet().stream().map(LOTS::at).toList() : List.of(),
                    (ledger, account) -> new GroundOwners(account, account.custody() instanceof ResourceCustody.Ground
                            ? account.lotQuantities().keySet().stream().map(id -> ledger.lots().get(id).economicOwnerId())
                                .collect(java.util.stream.Collectors.toUnmodifiableSet()) : Set.of()));
    private static final ImmutableGroupView<SubjectId, GroundOwners, SubjectId> OWNED_GROUND = new ImmutableGroupView<>();
    /** Closed title-addressed ground query, including a new lot in an unchanged account. */
    static List<CustodyAccount> groundAccounts(FungibleResourceLedger ledger, SubjectId owner) {
        var facts = GROUND_OWNERS.project(GROUND_OWNERS, ledger.accounts(), ledger);
        return OWNED_GROUND.unorderedRows(OWNED_GROUND, facts, GroundOwners::owners, owner).stream().map(GroundOwners::account).toList();
    }

    private static Image image(FungibleResourceLedger ledger) {
        var current = CURRENT.get().get(ledger.readEpoch());
        if (current != null && current.lots() == ledger.lots() && current.claims() == ledger.claims()
                && current.accounts() == ledger.accounts()) return current;
        // Only queried rows of the current active registry are retained. A local
        // claim change must not discard every other account's balance. Replaced or
        // withdrawn accounts (including a new world) release their old evidence.
        var available = current == null ? new HashMap<SubjectId, Available>() : current.available();
        if (current != null) {
            ImmutableMapChanges.forEachIdentityChangedKey(current.accounts(), ledger.accounts(), available::remove);
            // Changed records can alter owner/kind/reservation with an entirely
            // unchanged custody row. ALL current declared holders are affected.
            ImmutableMapChanges.forEachIdentityChangedKey(current.lots(), ledger.lots(), id ->
                    FungibleAccountReferences.lotHolders(ledger.accounts(), id).forEach(row -> available.remove(row.id())));
            ImmutableMapChanges.forEachIdentityChangedKey(current.claims(), ledger.claims(), id ->
                    FungibleAccountReferences.claimHolders(ledger.accounts(), id).forEach(row -> available.remove(row.id())));
        }
        current = new Image(ledger.lots(), ledger.claims(), ledger.accounts(), available);
        CURRENT.get().put(ledger.readEpoch(), current);
        return current;
    }

    /** Current rows from declared custody. Membership/value changes update only
     * affected groups; no account edit rebuilds every holder's placement directory. */
    private static List<CustodyAccount> at(FungibleResourceLedger ledger, Query query) {
        return at(ledger, query, false);
    }
    private static List<CustodyAccount> at(FungibleResourceLedger ledger, Query query, boolean producerOrder) {
        // A compartment can hold independent cargo/provision accounts. These
        // read-only groups retain each account; singular callers reject ambiguity.
        // accountsAt alone promises the producer's order.
        var view = CUSTODIES.get().computeIfAbsent(ledger.readEpoch(), ignored -> new ImmutableGroupView<>());
        return producerOrder
                ? view.rows(FungibleResourceReadIndex.class, ledger.accounts(), FungibleResourceReadIndex::memberships, query)
                : view.unorderedRows(FungibleResourceReadIndex.class, ledger.accounts(), FungibleResourceReadIndex::memberships, query);
    }
    private static Set<Query> memberships(CustodyAccount account) {
        var groups = new HashSet<Query>(); groups.add(new HolderQuery(account.custody()));
        if (account.custody() instanceof ResourceCustody.Container holder) groups.add(new ContainerQuery(holder.containerId()));
        else if (account.custody() instanceof ResourceCustody.Actor holder) groups.add(new ActorQuery(holder.actorId()));
        else if (account.custody() instanceof ResourceCustody.Ground) groups.add(GroundQuery.INSTANCE);
        return groups;
    }
    private static List<CustodyAccount> sorted(List<CustodyAccount> rows) {
        return rows.size() < 2 ? rows : rows.stream().sorted(Comparator.comparing(CustodyAccount::id)).toList();
    }

    private static Map<Balance, Quantities> balances(FungibleResourceLedger ledger, CustodyAccount account) {
        var balances = new HashMap<Balance, Quantities>();
        for (var entry : account.lotQuantities().entrySet()) {
            var lot = ledger.lots().get(entry.getKey()); int quantity = entry.getValue();
            balances.merge(new Balance(lot.economicOwnerId(), lot.itemKind()), new Quantities(quantity, quantity),
                    (a, b) -> new Quantities(Math.addExact(a.held(), b.held()), Math.addExact(a.available(), b.available())));
        }
        for (var entry : account.claimQuantities().entrySet()) {
            var claim = ledger.claims().get(entry.getKey());
            balances.compute(new Balance(claim.economicOwnerId(), claim.itemKind()), (key, value) -> {
                var stock = value == null ? Quantities.ZERO : value;
                return new Quantities(stock.held(), Math.subtractExact(stock.available(), entry.getValue()));
            });
        }
        return Map.copyOf(balances);
    }
}
