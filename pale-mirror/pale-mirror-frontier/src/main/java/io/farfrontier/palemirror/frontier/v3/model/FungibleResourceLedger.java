package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import static io.farfrontier.palemirror.frontier.v3.model.FungibleResourceValidation.*;

/**
 * Immutable source of truth for ordinary resources.  Lots carry economic lineage, allocations
 * carry stable reservations, accounts carry custody, and bindings only describe a current HOT
 * Vanilla layout.  No map here is a derived stock counter.
 */
public final class FungibleResourceLedger {
    private static final ImmutableGroupView<SubjectId, PhysicalStackBinding, SubjectId> BINDINGS_BY_ACCOUNT = new ImmutableGroupView<>();
    /** Exact current rows by their producer-declared account, with sparse immutable-input invalidation. */
    public java.util.List<PhysicalStackBinding> bindingsAtAccount(SubjectId account) {
        return BINDINGS_BY_ACCOUNT.rows(FungibleResourceLedger.class, bindings, row -> java.util.Set.of(row.accountId()), account);
    }
    // Disposable indexing scope shared only by trusted successors. It is neither
    // serialized nor compared as economic state; hydration starts a fresh scope.
    private final transient Object readEpoch;
    Object readEpoch() { return readEpoch; }
    private final Map<SubjectId, ResourceLot> lots;
    private final Map<SubjectId, ClaimAllocation> claims;
    private final Map<SubjectId, CustodyAccount> accounts;
    private final Map<SubjectId, PhysicalStackBinding> bindings;
    public Map<SubjectId, ResourceLot> lots() { return lots; }
    public Map<SubjectId, ClaimAllocation> claims() { return claims; }
    public Map<SubjectId, CustodyAccount> accounts() { return accounts; }
    public Map<SubjectId, PhysicalStackBinding> bindings() { return bindings; }
    @Override public boolean equals(Object other) {
        return this == other || other instanceof FungibleResourceLedger value && lots.equals(value.lots)
                && claims.equals(value.claims) && accounts.equals(value.accounts) && bindings.equals(value.bindings);
    }
    @Override public int hashCode() {
        return ((lots.hashCode() * 31 + claims.hashCode()) * 31 + accounts.hashCode()) * 31 + bindings.hashCode();
    }
    @Override public String toString() {
        return "FungibleResourceLedger[lots=" + lots + ", claims=" + claims + ", accounts=" + accounts + ", bindings=" + bindings + "]";
    }
    public static final int MAX_LOTS = 16_384;
    public static final int MAX_CLAIMS = 16_384;
    public static final int MAX_ACCOUNTS = 16_384;
    public static final int MAX_BINDINGS = 16_384;

    /** External/bootstrap/hydration input always receives a complete conservation audit. */
    public FungibleResourceLedger(Map<SubjectId, ResourceLot> lots, Map<SubjectId, ClaimAllocation> claims,
                                  Map<SubjectId, CustodyAccount> accounts, Map<SubjectId, PhysicalStackBinding> bindings) {
        readEpoch = new Object();
        this.lots = ImmutableLookupMap.copyOf(lots); this.claims = ImmutableLookupMap.copyOf(claims);
        this.accounts = ImmutableLookupMap.copyOf(accounts); this.bindings = ImmutableLookupMap.copyOf(bindings);
        validateComplete();
    }
    /** Internal successors close every invariant over exact changes from a valid immutable image. */
    private FungibleResourceLedger(FungibleResourceLedger before, Map<SubjectId, ResourceLot> lots,
                                  Map<SubjectId, ClaimAllocation> claims, Map<SubjectId, CustodyAccount> accounts,
                                  Map<SubjectId, PhysicalStackBinding> bindings) {
        readEpoch = before.readEpoch;
        this.lots = ImmutableLookupMap.copyOf(lots); this.claims = ImmutableLookupMap.copyOf(claims);
        this.accounts = ImmutableLookupMap.copyOf(accounts); this.bindings = ImmutableLookupMap.copyOf(bindings);
        FungibleResourceDeltaValidation.validate(before, this.lots, this.claims, this.accounts, this.bindings);
    }
    void validateComplete() {
        FungibleResourceValidation.validateComplete(lots, claims, accounts, bindings);
    }

    /** Only COLD claim admission uses this operation constructor. Lots, addresses,
     * custody placement and all other accounts are inherited unchanged from an already
     * valid immutable predecessor. A fresh claim is allocated in full to exactly one
     * existing unbound account, whose complete backing/pinning rules are rechecked.
     * These facts preserve every global total without re-summing unrelated accounts. */
    private FungibleResourceLedger(FungibleResourceLedger before, ClaimAllocation claim, SubjectId accountId) {
        readEpoch = before.readEpoch;
        Objects.requireNonNull(claim, "claim allocation");
        var account = before.requireAccount(accountId);
        before.requireNoPhysicalBinding(account.id(), "reserve");
        var reservation = before.reserve(account, claim);
        if (reservation.claims().size() > MAX_CLAIMS)
            throw new IllegalArgumentException("fungible resource retention limit exceeded");
        FungibleResourceValidation.validateAccount(before.lots, reservation.claims(), reservation.account());
        this.lots = before.lots; this.bindings = before.bindings;
        this.claims = ImmutableLookupMap.copyOf(reservation.claims());
        this.accounts = ImmutableLookupMap.withEntry(before.accounts, account.id(), reservation.account());
    }

    /** The resource owner alone applies a closed proof tied to its exact predecessor. */
    private FungibleResourceLedger(FungibleResourceAccrual.Prepared delta) {
        readEpoch = delta.before().readEpoch;
        lots = delta.lots(); accounts = delta.accounts();
        claims = delta.before().claims; bindings = delta.before().bindings;
        if (ImmutableInvariantCheck.fullAudit()) validateComplete();
    }

    public static FungibleResourceLedger empty() { return new FungibleResourceLedger(Map.of(), Map.of(), Map.of(), Map.of()); }

    /** Transfers only allocated economic rights; physical holder and exact total stay unchanged. */
    public FungibleResourceLedger transferTitle(ResourceTitleTransfer transfer) {
        return ResourceTitleTransferSupport.transfer(this, Objects.requireNonNull(transfer, "title transfer"));
    }

    public FungibleResourceLedger partitionClaim(ResourceClaimPartition partition) {
        return ResourceClaimPartitionSupport.apply(this, Objects.requireNonNull(partition, "claim partition"));
    }

    /** Creates one initial lot/account pair for an authorized resource producer. */
    public FungibleResourceLedger issue(ResourceLot lot, CustodyAccount account) {
        return new FungibleResourceLedger(FungibleResourceAccrual.issue(this, lot, account));
    }
    /** Recipe-only append; the finite account remains the original custody. */
    FungibleResourceLedger issueInto(ResourceLot lot, SubjectId accountId, ResourceCustody custody) {
        var account = accounts.get(accountId);
        if (account == null) return issue(lot, new CustodyAccount(accountId, custody, Map.of(lot.id(), lot.quantity()), Map.of()));
        requireNoPhysicalBinding(accountId, "recipe output append");
        if (!account.custody().equals(custody) || lots.containsKey(lot.id())
                || account.lotQuantities().keySet().stream().anyMatch(id -> !requireLot(id).itemKind().equals(lot.itemKind())
                    || !requireLot(id).economicOwnerId().equals(lot.economicOwnerId())))
            throw new IllegalArgumentException("recipe output is incompatible with existing custody");
        var quantities = new HashMap<>(account.lotQuantities()); quantities.put(lot.id(), lot.quantity());
        return new FungibleResourceLedger(this, ImmutableLookupMap.withEntry(lots, lot.id(), lot), claims,
                ImmutableLookupMap.withEntry(accounts, accountId, account.withQuantities(quantities, account.claimQuantities())), bindings);
    }

    /**
     * Accounts confirmed COLD extraction output in the same bounded actor-held part.
     * The producer must derive {@code next} from its exact effect
     * receipt; this owner rejects metadata changes, skipped quantities and a
     * second live cargo lot instead of converting them into new stock.
     */
    public FungibleResourceLedger accrueColdActorExtractionPart(
            io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output extracted,
            ResourceLot next, SubjectId accountId, SubjectId actorId) {
        return accrueColdActorExtractionPart(extracted, next, accountId, actorId, java.util.Optional.empty());
    }
    public FungibleResourceLedger accrueColdActorExtractionPart(
            io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output extracted,
            ResourceLot next, SubjectId accountId, SubjectId actorId, java.util.Optional<ActorItemSlot> presentation) {
        Objects.requireNonNull(presentation);
        Objects.requireNonNull(extracted, "confirmed extraction output");
        Objects.requireNonNull(next, "next actor-held extraction part");
        Objects.requireNonNull(accountId, "actor extraction account");
        Objects.requireNonNull(actorId, "extraction actor");
        if (!next.itemKind().equals(extracted.itemKind()) || next.quantity() > 64 || !next.lineage().isEmpty()) {
            throw new IllegalArgumentException("extraction part must match its bounded original output");
        }
        CustodyAccount account = accounts.get(accountId);
        if (account == null) {
            ActorCarriedResources.requireNewAccountCapacity(this, actorId, accountId);
            if (next.quantity() != extracted.quantity() || lots.containsKey(next.id())) {
                throw new IllegalArgumentException("first actor extraction must create its exact output and account");
            }
            return issue(next, new CustodyAccount(accountId, new ResourceCustody.Actor(actorId),
                    Map.of(next.id(), extracted.quantity()), Map.of(), presentation));
        }
        if (presentation.isPresent() && !account.actorPresentation().equals(presentation))
            throw new IllegalArgumentException("extraction accrual cannot change its retained actor slot");
        return new FungibleResourceLedger(FungibleResourceAccrual.prepare(this, extracted, next, accountId, actorId));
    }

    /**
     * The HOT counterpart retains the same actor slot, entity and authority
     * epoch while an actually observed stack grows by the exact extracted quantity. The physical
     * adapter must prove the Vanilla postcondition before submitting this
     * trusted observation; this transition never fabricates that proof.
     */
    public FungibleResourceLedger accrueObservedActorExtractionPart(
                                                                 io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output extracted,
                                                                 ResourceLot next, SubjectId accountId,
                                                                 SubjectId actorId, long authorityEpoch,
                                                                 FungiblePhysicalObservation.Stack observed) {
        Objects.requireNonNull(extracted, "observed extraction output");
        Objects.requireNonNull(next, "next observed extraction part");
        Objects.requireNonNull(accountId, "observed actor extraction account");
        Objects.requireNonNull(actorId, "observed extraction actor");
        Objects.requireNonNull(observed, "observed actor stack");
        if (authorityEpoch < 1 || !(observed.address() instanceof PhysicalStackAddress.ActorStack hand)
                || !hand.actorId().equals(actorId)
                || !observed.itemKind().equals(extracted.itemKind())
                || observed.quantity() != next.quantity() || next.quantity() > 64 || !next.lineage().isEmpty()
                || !next.itemKind().equals(extracted.itemKind())) {
            throw new IllegalArgumentException("observed extraction part lacks its exact actor slot or bounded output quantity");
        }
        CustodyAccount account = accounts.get(accountId);
        if (account == null) {
            ActorItemSlot presentation = switch (observed.address()) {
                case PhysicalStackAddress.ActorHand addressHand -> new ActorItemSlot.Hand(addressHand.hand());
                case PhysicalStackAddress.ActorPocket pocket -> new ActorItemSlot.Pocket(pocket.slot());
                default -> throw new IllegalArgumentException("extraction observation has no actor slot");
            };
            FungibleResourceLedger first = accrueColdActorExtractionPart(extracted, next, accountId, actorId, java.util.Optional.of(presentation));
            return first.rebind(accountId, authorityEpoch,
                    FungiblePhysicalObservation.bind(first, accountId, authorityEpoch, List.of(observed)));
        }
        PhysicalStackBinding old = observedExtractionPredecessor(extracted, next, account, actorId, authorityEpoch, observed.address())
                .orElseThrow(() -> new IllegalArgumentException("observed extraction accrual lacks its exact bound predecessor part"));
        PhysicalStackBinding replacement = new PhysicalStackBinding(old.id(), accountId, old.address(), authorityEpoch,
                extracted.itemKind(), Map.of(next.id(), next.quantity()), Map.of());
        Map<SubjectId, ResourceLot> nextLots = new HashMap<>(lots);
        nextLots.put(next.id(), next);
        Map<SubjectId, CustodyAccount> nextAccounts = new HashMap<>(accounts);
        nextAccounts.put(accountId, account.withQuantities(Map.of(next.id(), next.quantity()), Map.of()));
        Map<SubjectId, PhysicalStackBinding> nextBindings = new HashMap<>(bindings);
        nextBindings.put(old.id(), replacement);
        return new FungibleResourceLedger(this, nextLots, claims, nextAccounts, nextBindings);
    }

    /** A returning body can already carry the stack while its current binding
     * is still in flight. Native producers must wait before changing that stack. */
    public java.util.Optional<PhysicalStackBinding> observedExtractionPredecessor(
            io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output extracted, ResourceLot next,
            SubjectId accountId, SubjectId actorId, long authorityEpoch, PhysicalStackAddress address) {
        var account = accounts.get(accountId);
        return account == null ? java.util.Optional.empty() : observedExtractionPredecessor(extracted, next, account, actorId, authorityEpoch, address);
    }

    private java.util.Optional<PhysicalStackBinding> observedExtractionPredecessor(
            io.farfrontier.palemirror.frontier.v3.model.extraction.BlockExtraction.Output extracted, ResourceLot next,
            CustodyAccount account, SubjectId actorId, long authorityEpoch, PhysicalStackAddress address) {
        var prior = lots.get(next.id());
        if (!(account.custody() instanceof ResourceCustody.Actor actor) || !actor.actorId().equals(actorId)
                || prior == null || !account.lotQuantities().equals(Map.of(next.id(), prior.quantity())) || !account.claimQuantities().isEmpty()
                || !extracted.itemKind().equals(next.itemKind()) || next.quantity() > 64
                || next.quantity() != Math.addExact(prior.quantity(), extracted.quantity()) || !next.withQuantity(prior.quantity()).equals(prior))
            return java.util.Optional.empty();
        var current = bindingsAtAccount(account.id());
        if (current.size() != 1) return java.util.Optional.empty();
        var binding = current.getFirst();
        return binding.authorityEpoch() == authorityEpoch && binding.address().equals(address)
                && binding.lotQuantities().equals(account.lotQuantities()) && binding.claimQuantities().isEmpty()
                ? java.util.Optional.of(binding) : java.util.Optional.empty();
    }

    /** Delivers one completed COLD field part only after its exact cell prefix made that part ready. */
    public FungibleResourceLedger deliverColdActorHarvestPart(ResourceFieldCycle cycle, SubjectId economicOwnerId,
                                                              int issuedQuantityBefore, SubjectId actorAccountId,
                                                              SubjectId actorId, SubjectId depotAccountId) {
        ResourceLot part = readyActorHarvestPart(cycle, economicOwnerId, issuedQuantityBefore, actorAccountId, actorId);
        CustodyAccount source = requireAccount(actorAccountId);
        CustodyAccount destination = fieldDepotAccount(economicOwnerId, depotAccountId, part);
        requireNoPhysicalBinding(source.id(), "COLD actor harvest delivery");
        if (accounts.containsKey(destination.id())) requireNoPhysicalBinding(destination.id(), "COLD field depot delivery");
        Map<SubjectId, CustodyAccount> next = new HashMap<>(accounts);
        next.remove(source.id());
        CustodyAccount existing = accounts.get(destination.id());
        next.put(destination.id(), existing == null ? destination : accountWithAdded(existing, Map.of(part.id(), part.quantity()), Map.of()));
        return new FungibleResourceLedger(this, lots, claims, next, bindings);
    }

    /** HOT counterpart: one exact actor hand becomes a fenced depot layout in the same transaction. */
    public FungibleResourceLedger deliverObservedActorHarvestPart(ResourceFieldCycle cycle, SubjectId economicOwnerId,
                                                                  int issuedQuantityBefore, SubjectId actorAccountId,
                                                                  SubjectId actorId, java.util.UUID entityId,
                                                                  SubjectId depotAccountId, long actorEpoch, long depotEpoch,
                                                                  List<PhysicalStackBinding> observedDepotBindings) {
        ResourceLot part = readyActorHarvestPart(cycle, economicOwnerId, issuedQuantityBefore, actorAccountId, actorId);
        Objects.requireNonNull(entityId, "field delivery actor body");
        List<PhysicalStackBinding> hand = bindings.values().stream()
                .filter(binding -> binding.accountId().equals(actorAccountId)).toList();
        if (actorEpoch < 1 || hand.size() != 1 || hand.getFirst().authorityEpoch() != actorEpoch
                || !hand.getFirst().address().equals(new PhysicalStackAddress.ActorHand(actorId, entityId))
                || !hand.getFirst().lotQuantities().equals(Map.of(part.id(), part.quantity()))
                || !hand.getFirst().claimQuantities().isEmpty())
            throw new IllegalArgumentException("field delivery lacks its exact bound farmer hand");
        CustodyAccount destination = fieldDepotAccount(economicOwnerId, depotAccountId, part);
        return transferObserved(actorAccountId, destination, accounts.containsKey(depotAccountId),
                actorEpoch, depotEpoch, Map.of(part.id(), part.quantity()), Map.of(), List.of(), observedDepotBindings);
    }

    /**
     * Builds the exact successor binding from actual chest slots, then commits the actor-hand
     * transfer. The temporary ledger has the lot at the depot only for layout validation; it
     * is never published before the real observed handoff clears the farmer's bound hand.
     */
    public FungibleResourceLedger deliverObservedActorHarvestStacks(ResourceFieldCycle cycle, SubjectId economicOwnerId,
                                                                    int issuedQuantityBefore, SubjectId actorAccountId,
                                                                    SubjectId actorId, java.util.UUID entityId,
                                                                    SubjectId depotAccountId, long actorEpoch, long depotEpoch,
                                                                    List<FungiblePhysicalObservation.Stack> observedDepotStacks) {
        ResourceLot part = readyActorHarvestPart(cycle, economicOwnerId, issuedQuantityBefore, actorAccountId, actorId);
        CustodyAccount destination = fieldDepotAccount(economicOwnerId, depotAccountId, part);
        CustodyAccount current = accounts.get(depotAccountId);
        CustodyAccount projected = current == null ? destination
                : accountWithAdded(current, Map.of(part.id(), part.quantity()), Map.of());
        Map<SubjectId, CustodyAccount> projectedAccounts = new HashMap<>(accounts);
        projectedAccounts.remove(actorAccountId);
        projectedAccounts.put(depotAccountId, projected);
        Map<SubjectId, PhysicalStackBinding> projectedBindings = FungibleBindingRepartition.withoutAccount(bindings, actorAccountId);
        projectedBindings = FungibleBindingRepartition.withoutAccount(projectedBindings, depotAccountId);
        FungibleResourceLedger projectedLedger = new FungibleResourceLedger(this, lots, claims, projectedAccounts, projectedBindings);
        List<PhysicalStackBinding> destinationBindings = FungiblePhysicalObservation.bind(projectedLedger,
                depotAccountId, depotEpoch, Objects.requireNonNull(observedDepotStacks, "observed harvest chest layout"));
        return deliverObservedActorHarvestPart(cycle, economicOwnerId, issuedQuantityBefore, actorAccountId,
                actorId, entityId, depotAccountId, actorEpoch, depotEpoch, destinationBindings);
    }

    private ResourceLot readyActorHarvestPart(ResourceFieldCycle cycle, SubjectId economicOwnerId,
                                              int issuedQuantityBefore, SubjectId actorAccountId, SubjectId actorId) {
        Objects.requireNonNull(cycle, "field delivery cycle");
        Objects.requireNonNull(economicOwnerId, "field delivery economic owner");
        Objects.requireNonNull(actorId, "field delivery actor");
        ResourceLot part = ResourceFieldYield.nextReadyLot(cycle.siteId(), economicOwnerId, cycle,
                cycle.accountedCount(), issuedQuantityBefore)
                .orElseThrow(() -> new IllegalArgumentException("field delivery has no completed positive part"));
        CustodyAccount source = requireAccount(actorAccountId);
        if (!(source.custody() instanceof ResourceCustody.Actor actor) || !actor.actorId().equals(actorId)
                || !source.lotQuantities().equals(Map.of(part.id(), part.quantity()))
                || !source.claimQuantities().isEmpty() || !part.equals(lots.get(part.id())))
            throw new IllegalArgumentException("field delivery lacks its exact actor-held part");
        return part;
    }

    private CustodyAccount fieldDepotAccount(SubjectId economicOwnerId, SubjectId depotAccountId, ResourceLot part) {
        Objects.requireNonNull(depotAccountId, "field delivery depot account");
        CustodyAccount existing = accounts.get(depotAccountId);
        ResourceCustody.Container expected = new ResourceCustody.Container(FrontierWorldState.depotId(economicOwnerId));
        if (existing != null) {
            if (!existing.custody().equals(expected))
                throw new IllegalArgumentException("field delivery has a foreign depot account");
            return existing;
        }
        return new CustodyAccount(depotAccountId, expected, Map.of(part.id(), part.quantity()), Map.of());
    }

    /** Reserves part of the already-accounted stock without creating a second resource balance. */
    public FungibleResourceLedger reserve(ClaimAllocation claim, SubjectId accountId) {
        return new FungibleResourceLedger(this, claim, accountId);
    }

    /**
     * Reserves a portion already held under one live physical authority without dropping it to
     * COLD custody.  The physical stacks do not change; their retained binding allocations are
     * deterministically extended at the same authority epoch.
     */
    public FungibleResourceLedger reserveBound(ClaimAllocation claim, SubjectId accountId, long authorityEpoch) {
        Objects.requireNonNull(claim, "claim allocation"); CustodyAccount account = requireAccount(accountId);
        if (authorityEpoch < 1) throw new IllegalArgumentException("bound claim authority epoch must be positive");
        List<PhysicalStackBinding> current = bindings.values().stream().filter(binding -> binding.accountId().equals(account.id())).toList();
        if (current.isEmpty() || current.stream().anyMatch(binding -> binding.authorityEpoch() != authorityEpoch)) {
            throw new IllegalArgumentException("bound claim does not own the current physical custody");
        }
        Reservation reservation = reserve(account, claim);
        FungibleResourceLedger unbound = withAccount(reservation.account(), reservation.claims(), FungibleBindingRepartition.withoutAccount(bindings, account.id()));
        return unbound.rebind(account.id(), authorityEpoch,
                FungiblePhysicalObservation.allocateClaims(unbound, account.id(), current));
    }

    /** Releases an unspent COLD allocation when its owning work is cancelled before effect. */
    public FungibleResourceLedger releaseClaim(SubjectId accountId, SubjectId claimId) {
        CustodyAccount account = requireAccount(accountId); requireNoPhysicalBinding(account.id(), "claim release");
        ClaimAllocation claim = claims.get(Objects.requireNonNull(claimId, "released claim"));
        if (claim == null || account.claimQuantities().getOrDefault(claimId, 0) != claim.quantity()) {
            throw new IllegalArgumentException("claim release does not own one current complete allocation");
        }
        Map<SubjectId, ClaimAllocation> nextClaims = ImmutableLookupMap.withoutEntry(claims, claimId);
        Map<SubjectId, Integer> nextQuantities = new HashMap<>(account.claimQuantities()); nextQuantities.remove(claimId);
        return withAccount(account.withQuantities(account.lotQuantities(), nextQuantities), nextClaims, bindings);
    }

    /** Releases one complete reservation under its current HOT epoch without changing physical stock. */
    public FungibleResourceLedger releaseBoundClaim(SubjectId accountId, SubjectId claimId, long authorityEpoch) {
        CustodyAccount account = requireAccount(accountId);
        var current = bindings.values().stream().filter(binding -> binding.accountId().equals(account.id())).toList();
        if (authorityEpoch < 1 || current.isEmpty()
                || current.stream().anyMatch(binding -> binding.authorityEpoch() != authorityEpoch))
            throw new IllegalArgumentException("bound claim release does not own the current physical custody");
        // Release commercial metadata only: preserve every stack address, lot, count and epoch.
        var unbound = withAccount(account, claims, FungibleBindingRepartition.withoutAccount(bindings, account.id())).releaseClaim(account.id(), claimId);
        Map<SubjectId, PhysicalStackBinding> nextBindings = new HashMap<>(bindings);
        for (var binding : current) {
            var nextClaims = new HashMap<>(binding.claimQuantities()); nextClaims.remove(claimId);
            nextBindings.put(binding.id(), new PhysicalStackBinding(binding.id(), binding.accountId(), binding.address(),
                    binding.authorityEpoch(), binding.itemKind(), binding.lotQuantities(), nextClaims, binding.playerSaveFence()));
        }
        return new FungibleResourceLedger(unbound, unbound.lots, unbound.claims, unbound.accounts, nextBindings);
    }

    /** Releases named allocations across their current HOT layout after an observed physical loss. */
    public FungibleResourceLedger transferClaimOwner(ClaimAllocation previous, ClaimAllocation next) {
        if (!previous.equals(claims.get(previous.id())) || !previous.id().equals(next.id())
                || !previous.economicOwnerId().equals(next.economicOwnerId()) || !previous.itemKind().equals(next.itemKind())
                || previous.quantity() != next.quantity() || !previous.lotQuantities().equals(next.lotQuantities()))
            throw new IllegalArgumentException("claim-owner transfer cannot alter a resource allocation");
        var changed = ImmutableLookupMap.withEntry(claims, next.id(), next);
        return new FungibleResourceLedger(this, lots, changed, accounts, bindings);
    }

    public FungibleResourceLedger releaseClaims(java.util.Set<SubjectId> claimIds) {
        Objects.requireNonNull(claimIds, "released claim ids");
        if (claimIds.isEmpty() || claimIds.stream().anyMatch(id -> !claims.containsKey(id))) {
            throw new IllegalArgumentException("claim forfeiture must name current allocations");
        }
        Map<SubjectId, ClaimAllocation> nextClaims = new HashMap<>(claims); claimIds.forEach(nextClaims::remove);
        Map<SubjectId, CustodyAccount> nextAccounts = new HashMap<>();
        accounts.forEach((id, account) -> {
            Map<SubjectId, Integer> accountClaims = new HashMap<>(account.claimQuantities()); claimIds.forEach(accountClaims::remove);
            nextAccounts.put(id, account.withQuantities(account.lotQuantities(), accountClaims));
        });
        Map<SubjectId, PhysicalStackBinding> nextBindings = new HashMap<>();
        bindings.forEach((id, binding) -> {
            Map<SubjectId, Integer> bindingClaims = new HashMap<>(binding.claimQuantities()); claimIds.forEach(bindingClaims::remove);
            nextBindings.put(id, new PhysicalStackBinding(binding.id(), binding.accountId(), binding.address(), binding.authorityEpoch(),
                    binding.itemKind(), binding.lotQuantities(), bindingClaims, binding.playerSaveFence()));
        });
        return new FungibleResourceLedger(this, lots, nextClaims, nextAccounts, nextBindings);
    }

    /** Exact zero-sum custody transfer; the caller names both lot and claim portions. */
    public FungibleResourceLedger transfer(SubjectId fromId, SubjectId toId, Map<SubjectId, Integer> lotQuantities,
                                            Map<SubjectId, Integer> claimQuantities) {
        CustodyAccount from = requireAccount(fromId); CustodyAccount to = requireAccount(toId);
        requireNonActorTransfer(from, to);
        requireNoPhysicalBinding(from.id(), "transfer"); requireNoPhysicalBinding(to.id(), "transfer");
        if (from.id().equals(to.id())) throw new IllegalArgumentException("fungible transfer requires distinct custody accounts");
        requireSubset(from.lotQuantities(), lotQuantities, "lot transfer"); requireOptionalSubset(from.claimQuantities(), claimQuantities, "claim transfer");
        if (sum(lotQuantities) != sum(claimQuantities) && !claimQuantities.isEmpty()) throw new IllegalArgumentException("claimed transfer must preserve exact resource quantity");
        Map<SubjectId, Integer> remainingLots = subtract(from.lotQuantities(), lotQuantities);
        Map<SubjectId, Integer> remainingClaims = subtract(from.claimQuantities(), claimQuantities);
        var next = transferredAccounts(from, remainingLots, remainingClaims, accountWithAdded(to, lotQuantities, claimQuantities));
        return new FungibleResourceLedger(this, lots, claims, next, FungibleBindingRepartition.withoutAccount(bindings, from.id()));
    }

    /** Opens a newly observed player/container/carrier account by moving exact extant quantities into it. */
    public FungibleResourceLedger transferToNewAccount(SubjectId fromId, CustodyAccount destination) {
        CustodyAccount from = requireAccount(fromId); Objects.requireNonNull(destination, "new custody account");
        requireNonActorTransfer(from, destination);
        return transferToNewAccountChecked(from, destination);
    }

    /** Read-only canonical portion validation, shared by admission and actual transfer. */
    public CustodyAccount requireActorOrderSource(ActorResourceItemOrder order) {
        return FungibleActorOrderTransfer.accounts(this, order).source();
    }

    /**
     * One COLD work-owned container/actor handoff. The caller must have proved arrival at the
     * order's station; this ledger proves exact account/claim/custody conservation, never motion.
     * A loaded source or destination cannot use this operation while its physical bindings live.
     */
    public FungibleResourceLedger transferActorOrderCold(ActorResourceItemOrder order) {
        if (order.endpointKind() == ActorResourceItemOrder.EndpointKind.GROUND_ITEM)
            throw new IllegalStateException("ground pickup requires its current native item witness");
        return previewUnboundActorTransfer(order);
    }
    /** Package-local quantity preview for the observed path; it cannot publish a physical receipt. */
    FungibleResourceLedger previewUnboundActorTransfer(ActorResourceItemOrder order) {
        FungibleActorOrderTransfer.Accounts transfer = FungibleActorOrderTransfer.accounts(this, order);
        requireNoPhysicalBinding(transfer.source().id(), "actor item transfer");
        if (transfer.destinationExists()) {
            requireNoPhysicalBinding(transfer.destination().id(), "actor item transfer");
            return transferBetweenAccounts(transfer.source(), transfer.destination(), transfer.lots(), transfer.claims());
        }
        return transferToNewAccountChecked(transfer.source(), transfer.destination());
    }

    /**
     * The loaded counterpart consumes only an actual source-and-hand observation under both
     * explicit epochs. A job/intent owner must establish durable-before-effect and confirm the
     * physical postcondition before publishing the returned ledger.
     */
    public FungibleResourceLedger transferActorOrderObserved(ActorResourceItemOrder order,
                                                              long sourceEpoch, long destinationEpoch,
                                                              List<PhysicalStackBinding> remainingSource,
                                                              List<PhysicalStackBinding> destinationBindings) {
        FungibleActorOrderTransfer.Accounts transfer = FungibleActorOrderTransfer.accounts(this, order);
        FungibleActorOrderTransfer.validateBindingAddresses(order, transfer.source().custody(), remainingSource);
        FungibleActorOrderTransfer.validateBindingAddresses(order, transfer.destination().custody(), destinationBindings);
        FungibleActorOrderTransfer.requireDeclaredStationPort(this, order, transfer, destinationBindings);
        return transferObserved(transfer.source().id(), transfer.destination(), transfer.destinationExists(),
                sourceEpoch, destinationEpoch, transfer.lots(), transfer.claims(), remainingSource, destinationBindings);
    }

    /**
     * Turns the two *observed post-effect* physical layouts into exact lot/claim bindings.
     * The caller still owns durable-before-effect and must prove that the same witnessed
     * actor and container performed the handoff. This helper does not infer a resource owner
     * or accept an arbitrary third-party stack as the destination.
     */
    public FungibleResourceLedger transferActorOrderObservedStacks(ActorResourceItemOrder order,
                                                                    long sourceEpoch, long destinationEpoch,
                                                                    List<FungiblePhysicalObservation.Stack> remainingSource,
                                                                    List<FungiblePhysicalObservation.Stack> destination) {
        return FungibleActorOrderTransfer.observedStacks(this, order, sourceEpoch, destinationEpoch,
                remainingSource, destination);
    }

    private FungibleResourceLedger transferToNewAccountChecked(CustodyAccount from, CustodyAccount destination) {
        requireNoPhysicalBinding(from.id(), "transfer");
        if (accounts.containsKey(destination.id()) || from.id().equals(destination.id())) throw new IllegalArgumentException("new custody account identity is already live");
        requireSubset(from.lotQuantities(), destination.lotQuantities(), "new custody account lots");
        requireOptionalSubset(from.claimQuantities(), destination.claimQuantities(), "new custody account claims");
        Map<SubjectId, Integer> remainingLots = subtract(from.lotQuantities(), destination.lotQuantities());
        Map<SubjectId, Integer> remainingClaims = subtract(from.claimQuantities(), destination.claimQuantities());
        var next = transferredAccounts(from, remainingLots, remainingClaims, destination);
        return new FungibleResourceLedger(this, lots, claims, next, FungibleBindingRepartition.withoutAccount(bindings, from.id()));
    }

    private FungibleResourceLedger transferBetweenAccounts(CustodyAccount from, CustodyAccount to,
                                                            Map<SubjectId, Integer> lotQuantities,
                                                            Map<SubjectId, Integer> claimQuantities) {
        if (from.id().equals(to.id())) throw new IllegalArgumentException("resource transfer requires distinct accounts");
        requireSubset(from.lotQuantities(), lotQuantities, "actor transfer lots");
        requireOptionalSubset(from.claimQuantities(), claimQuantities, "actor transfer claims");
        if (!claimQuantities.isEmpty() && sum(lotQuantities) != sum(claimQuantities))
            throw new IllegalArgumentException("actor transfer claims must preserve exact resource quantity");
        Map<SubjectId, Integer> remainingLots = subtract(from.lotQuantities(), lotQuantities);
        Map<SubjectId, Integer> remainingClaims = subtract(from.claimQuantities(), claimQuantities);
        var next = transferredAccounts(from, remainingLots, remainingClaims, accountWithAdded(to, lotQuantities, claimQuantities));
        return new FungibleResourceLedger(this, lots, claims, next, bindings);
    }

    /** Reserves one COLD contract portion and immediately gives that same portion to a new owner. */
    public FungibleResourceLedger reserveThenTransferToNewAccount(ClaimAllocation claim, SubjectId fromId, CustodyAccount destination) {
        Objects.requireNonNull(claim, "cargo claim");
        return reserve(claim, fromId).transferToNewAccount(fromId, destination);
    }

    /**
     * Delivers one complete COLD cargo account into a container and discharges its shipment
     * claims.  A lot may change economic owner only after it is isolated in the cargo account:
     * otherwise a partial shipment could silently retitle the sender's retained portion.
     */
    public FungibleResourceLedger deliverCargoToContainer(SubjectId cargoAccountId, CustodyAccount destination, SubjectId destinationOwner) {
        CustodyAccount cargo = requireAccount(cargoAccountId); Objects.requireNonNull(destination, "cargo destination");
        if (!(cargo.custody() instanceof ResourceCustody.Cargo) || !(destination.custody() instanceof ResourceCustody.Container))
            throw new IllegalArgumentException("cargo delivery requires cargo and container custody");
        Objects.requireNonNull(destinationOwner, "cargo destination owner");
        requireNoPhysicalBinding(cargo.id(), "cargo delivery");
        CustodyAccount currentDestination = accounts.get(destination.id());
        if (cargo.id().equals(destination.id()) || currentDestination != null && !currentDestination.equals(destination)) {
            throw new IllegalArgumentException("cargo delivery has an invalid destination account");
        }
        if (currentDestination == null && (!destination.lotQuantities().equals(cargo.lotQuantities()) || !destination.claimQuantities().isEmpty())) {
            throw new IllegalArgumentException("new cargo destination does not retain exactly the delivered lots");
        }
        if (currentDestination != null) requireNoPhysicalBinding(currentDestination.id(), "cargo delivery");
        for (Map.Entry<SubjectId, Integer> entry : cargo.lotQuantities().entrySet()) {
            ResourceLot lot = requireLot(entry.getKey());
            boolean retitled = !lot.economicOwnerId().equals(destinationOwner);
            boolean elsewhere = accounts.values().stream().filter(account -> !account.id().equals(cargo.id()))
                    .anyMatch(account -> account.lotQuantities().containsKey(lot.id()));
            if (retitled && (entry.getValue() != lot.quantity() || elsewhere)) {
                throw new IllegalArgumentException("cargo delivery cannot retitle an unisolated lot");
            }
        }
        Map<SubjectId, ResourceLot> nextLots = new HashMap<>(lots);
        cargo.lotQuantities().keySet().forEach(lotId -> {
            ResourceLot lot = requireLot(lotId);
            if (!lot.economicOwnerId().equals(destinationOwner)) nextLots.put(lotId, lot.withEconomicOwner(destinationOwner));
        });
        Map<SubjectId, ClaimAllocation> nextClaims = new HashMap<>(claims);
        cargo.claimQuantities().keySet().forEach(nextClaims::remove);
        Map<SubjectId, CustodyAccount> nextAccounts = new HashMap<>(accounts);
        nextAccounts.remove(cargo.id());
        nextAccounts.put(destination.id(), currentDestination == null ? destination : accountWithAdded(currentDestination, cargo.lotQuantities(), Map.of()));
        return new FungibleResourceLedger(this, nextLots, nextClaims, nextAccounts, bindings);
    }

    /**
     * Folds a COLD cargo account into a receiver that is already HOT, replacing only its current
     * fenced layout. The receipt must cover both the retained receiver stock and the arrival, so
     * there is no interval in which either side becomes spendable COLD.
     */
    public FungibleResourceLedger deliverObservedCargoToBoundContainer(SubjectId cargoAccountId, SubjectId destinationAccountId,
                                                                        SubjectId destinationOwner, long authorityEpoch,
                                                                        List<FungiblePhysicalObservation.Stack> observed) {
        CustodyAccount cargo = requireAccount(cargoAccountId); CustodyAccount destination = requireAccount(destinationAccountId);
        if (!(cargo.custody() instanceof ResourceCustody.Cargo) || !(destination.custody() instanceof ResourceCustody.Container))
            throw new IllegalArgumentException("observed cargo delivery requires cargo and container custody");
        Objects.requireNonNull(destinationOwner, "observed cargo destination owner");
        requireNoPhysicalBinding(cargo.id(), "observed cargo delivery");
        List<PhysicalStackBinding> current = bindings.values().stream().filter(binding -> binding.accountId().equals(destination.id())).toList();
        if (authorityEpoch < 1 || current.isEmpty() || current.stream().anyMatch(binding -> binding.authorityEpoch() != authorityEpoch)) {
            throw new IllegalArgumentException("observed cargo delivery has no current receiver authority");
        }
        for (Map.Entry<SubjectId, Integer> entry : cargo.lotQuantities().entrySet()) {
            ResourceLot lot = requireLot(entry.getKey());
            boolean retitled = !lot.economicOwnerId().equals(destinationOwner);
            boolean elsewhere = accounts.values().stream().filter(account -> !account.id().equals(cargo.id()))
                    .anyMatch(account -> account.lotQuantities().containsKey(lot.id()));
            if (retitled && (entry.getValue() != lot.quantity() || elsewhere)) {
                throw new IllegalArgumentException("observed cargo delivery cannot retitle an unisolated lot");
            }
        }
        Map<SubjectId, ResourceLot> nextLots = new HashMap<>(lots);
        cargo.lotQuantities().keySet().forEach(lotId -> {
            ResourceLot lot = requireLot(lotId);
            if (!lot.economicOwnerId().equals(destinationOwner)) nextLots.put(lotId, lot.withEconomicOwner(destinationOwner));
        });
        Map<SubjectId, ClaimAllocation> nextClaims = new HashMap<>(claims); cargo.claimQuantities().keySet().forEach(nextClaims::remove);
        Map<SubjectId, CustodyAccount> nextAccounts = new HashMap<>(accounts); nextAccounts.remove(cargo.id());
        nextAccounts.put(destination.id(), accountWithAdded(destination, cargo.lotQuantities(), Map.of()));
        FungibleResourceLedger combined = new FungibleResourceLedger(this, nextLots, nextClaims, nextAccounts, FungibleBindingRepartition.withoutAccount(bindings, destination.id()));
        return combined.rebind(destination.id(), authorityEpoch, FungiblePhysicalObservation.bind(combined, destination.id(), authorityEpoch, observed));
    }

    /**
     * Commits one observed partial physical handoff as one canonical transaction. The source
     * fence and both replacement layouts are checked together, so releasing a visible stack
     * cannot open an interim COLD-spending window before its player/hopper/drop custody exists.
     */
    public FungibleResourceLedger transferObservedToNewAccount(SubjectId fromId, CustodyAccount destination, long sourceEpoch,
                                                               long destinationEpoch, Map<SubjectId, Integer> lotQuantities,
                                                               Map<SubjectId, Integer> claimQuantities,
                                                               List<PhysicalStackBinding> remainingSource,
                                                               List<PhysicalStackBinding> destinationBindings) {
        requireNonActorTransfer(requireAccount(fromId), destination);
        return transferObserved(fromId, destination, false, sourceEpoch, destinationEpoch, lotQuantities, claimQuantities,
                remainingSource, destinationBindings);
    }

    /**
     * Commits a loaded-source removal into an unbound cargo account.  The source's replacement
     * HOT layout is fenced in the same transaction; cargo is deliberately COLD only after that
     * observed physical removal has become durable.
     */
    public FungibleResourceLedger transferObservedToColdNewAccount(SubjectId fromId, CustodyAccount destination, long sourceEpoch,
                                                                   Map<SubjectId, Integer> lotQuantities,
                                                                   Map<SubjectId, Integer> claimQuantities,
                                                                   List<PhysicalStackBinding> remainingSource) {
        CustodyAccount from = requireAccount(fromId); Objects.requireNonNull(destination, "observed cold destination");
        requireNonActorTransfer(from, destination);
        Objects.requireNonNull(remainingSource, "observed cold source layout");
        if (from.id().equals(destination.id()) || accounts.containsKey(destination.id()) || sourceEpoch < 1
                || !(destination.custody() instanceof ResourceCustody.Cargo)) {
            throw new IllegalArgumentException("observed cold transfer has an invalid destination or epoch");
        }
        List<PhysicalStackBinding> current = bindings.values().stream().filter(binding -> binding.accountId().equals(from.id())).toList();
        if (current.isEmpty() || current.stream().anyMatch(binding -> binding.authorityEpoch() != sourceEpoch)) {
            throw new IllegalArgumentException("observed cold transfer does not own the current source binding");
        }
        requireSubset(from.lotQuantities(), lotQuantities, "observed cold transfer lots");
        requireOptionalSubset(from.claimQuantities(), claimQuantities, "observed cold transfer claims");
        if (!claimQuantities.isEmpty() && sum(lotQuantities) != sum(claimQuantities)) {
            throw new IllegalArgumentException("observed cold claimed transfer must preserve exact quantity");
        }
        if (!destination.lotQuantities().equals(lotQuantities) || !destination.claimQuantities().equals(claimQuantities)) {
            throw new IllegalArgumentException("observed cold destination does not retain exactly the transferred quantities");
        }
        Map<SubjectId, Integer> remainingLots = subtract(from.lotQuantities(), lotQuantities);
        Map<SubjectId, Integer> remainingClaims = subtract(from.claimQuantities(), claimQuantities);
        if (remainingLots.isEmpty() != remainingSource.isEmpty()) {
            throw new IllegalArgumentException("observed cold source layout does not match remaining custody");
        }
        requireBindings(remainingSource, from.id(), sourceEpoch, "observed cold source layout");
        if (!boundQuantities(remainingSource, true).equals(remainingLots)
                || !boundQuantities(remainingSource, false).equals(remainingClaims)) {
            throw new IllegalArgumentException("observed cold source layout does not exactly account for its custody");
        }
        var nextAccounts = transferredAccounts(from, remainingLots, remainingClaims, destination);
        Map<SubjectId, PhysicalStackBinding> nextBindings = FungibleBindingRepartition.withoutAccount(bindings, from.id());
        for (PhysicalStackBinding binding : remainingSource) {
            if (nextBindings.put(binding.id(), binding) != null) throw new IllegalArgumentException("observed cold source binding identity is already live");
        }
        return new FungibleResourceLedger(this, lots, claims, nextAccounts, nextBindings);
    }

    /**
     * Reconciles a physical transfer into an already-known custody account without releasing
     * either side to COLD ownership between the source and destination observations.
     */
    public FungibleResourceLedger transferObservedToExistingAccount(SubjectId fromId, SubjectId destinationId, long sourceEpoch,
                                                                    long destinationEpoch, Map<SubjectId, Integer> lotQuantities,
                                                                    Map<SubjectId, Integer> claimQuantities,
                                                                    List<PhysicalStackBinding> remainingSource,
                                                                    List<PhysicalStackBinding> destinationBindings) {
        CustodyAccount destination = requireAccount(destinationId);
        requireNonActorTransfer(requireAccount(fromId), destination);
        return transferObserved(fromId, destination, true, sourceEpoch, destinationEpoch, lotQuantities,
                claimQuantities, remainingSource, destinationBindings);
    }

    /** Whole physically observed actor pocket/hand release, under its resource owner's fence.
     * This port accepts no container transfer or arbitrary replacement actor layout. */
    public FungibleResourceLedger releaseObservedActorAccountToGround(SubjectId accountId, SubjectId actorId,
            java.util.UUID bodyId, long sourceEpoch, ResourceCustody.Ground ground) {
        java.util.UUID carrierId = Objects.requireNonNull(ground).entityId();
        CustodyAccount source = requireAccount(accountId);
        List<PhysicalStackBinding> current = bindings.values().stream()
                .filter(binding -> binding.accountId().equals(accountId)).toList();
        if (!source.custody().equals(new ResourceCustody.Actor(actorId)) || !source.claimQuantities().isEmpty()
                || current.size() != 1 || current.getFirst().authorityEpoch() != sourceEpoch
                || !current.getFirst().lotQuantities().equals(source.lotQuantities()))
            throw new IllegalArgumentException("actor world release lacks one exact unclaimed bound account");
        boolean sameBody = switch (current.getFirst().address()) {
            case PhysicalStackAddress.ActorHand hand -> hand.actorId().equals(actorId) && hand.entityId().equals(bodyId);
            case PhysicalStackAddress.ActorPocket pocket -> pocket.actorId().equals(actorId) && pocket.entityId().equals(bodyId);
            default -> false;
        };
        if (!sameBody) throw new IllegalArgumentException("actor world release names a foreign body address");
        SubjectId destinationId = new SubjectId("custody:world-" + carrierId);
        CustodyAccount destination = new CustodyAccount(destinationId, ground,
                source.lotQuantities(), Map.of());
        PhysicalStackBinding drop = new PhysicalStackBinding(new SubjectId("binding:world-" + carrierId + "-e1"),
                destinationId, new PhysicalStackAddress.WorldEntity(carrierId), 1L, current.getFirst().itemKind(),
                source.lotQuantities(), Map.of());
        return transferObserved(accountId, destination, false, sourceEpoch, 1L, source.lotQuantities(), Map.of(),
                List.of(), List.of(drop));
    }

    private static void requireNonActorTransfer(CustodyAccount source, CustodyAccount destination) {
        if (source.custody() instanceof ResourceCustody.Actor || destination.custody() instanceof ResourceCustody.Actor)
            throw new IllegalArgumentException("actor-held resources require their typed work and handoff owner");
    }

    private FungibleResourceLedger transferObserved(SubjectId fromId, CustodyAccount destination, boolean destinationExists,
                                                     long sourceEpoch, long destinationEpoch,
                                                     Map<SubjectId, Integer> lotQuantities,
                                                     Map<SubjectId, Integer> claimQuantities,
                                                     List<PhysicalStackBinding> remainingSource,
                                                     List<PhysicalStackBinding> destinationBindings) {
        CustodyAccount from = requireAccount(fromId); Objects.requireNonNull(destination, "observed destination account");
        Objects.requireNonNull(remainingSource, "observed remaining source layout"); Objects.requireNonNull(destinationBindings, "observed destination layout");
        if (from.id().equals(destination.id()) || accounts.containsKey(destination.id()) != destinationExists
                || sourceEpoch < 1 || destinationEpoch < 1) {
            throw new IllegalArgumentException("observed handoff has an invalid destination account or epoch");
        }
        List<PhysicalStackBinding> current = bindings.values().stream().filter(binding -> binding.accountId().equals(from.id())).toList();
        if (current.isEmpty() || current.stream().anyMatch(binding -> binding.authorityEpoch() != sourceEpoch)) {
            throw new IllegalArgumentException("observed handoff does not own the current source binding");
        }
        List<PhysicalStackBinding> destinationCurrent = bindings.values().stream()
                .filter(binding -> binding.accountId().equals(destination.id())).toList();
        if (destinationCurrent.stream().anyMatch(binding -> binding.authorityEpoch() != destinationEpoch)) {
            throw new IllegalArgumentException("observed handoff does not own the current destination binding");
        }
        requireSubset(from.lotQuantities(), lotQuantities, "observed transfer lots"); requireOptionalSubset(from.claimQuantities(), claimQuantities, "observed transfer claims");
        if (!claimQuantities.isEmpty() && sum(lotQuantities) != sum(claimQuantities)) throw new IllegalArgumentException("observed claimed transfer must preserve exact quantity");
        CustodyAccount finalDestination = destinationExists
                ? accountWithAdded(destination, lotQuantities, claimQuantities)
                : destination;
        if (!destinationExists && (!destination.lotQuantities().equals(lotQuantities)
                || !destination.claimQuantities().equals(claimQuantities))) {
            throw new IllegalArgumentException("observed destination does not retain exactly the transferred quantities");
        }
        Map<SubjectId, Integer> remainingLots = subtract(from.lotQuantities(), lotQuantities);
        Map<SubjectId, Integer> remainingClaims = subtract(from.claimQuantities(), claimQuantities);
        if (remainingLots.isEmpty() != remainingSource.isEmpty()) throw new IllegalArgumentException("observed source layout does not match its remaining custody");
        requireBindings(remainingSource, from.id(), sourceEpoch, "observed source layout");
        requireBindings(destinationBindings, destination.id(), destinationEpoch, "observed destination layout");
        if (!boundQuantities(remainingSource, true).equals(remainingLots) || !boundQuantities(remainingSource, false).equals(remainingClaims)
                || !boundQuantities(destinationBindings, true).equals(finalDestination.lotQuantities())
                || !boundQuantities(destinationBindings, false).equals(finalDestination.claimQuantities())) {
            throw new IllegalArgumentException("observed handoff layout does not exactly account for its custody");
        }
        var nextAccounts = transferredAccounts(from, remainingLots, remainingClaims, finalDestination);
        Map<SubjectId, PhysicalStackBinding> nextBindings = FungibleBindingRepartition.withoutAccount(bindings, from.id());
        if (destinationExists) nextBindings = FungibleBindingRepartition.withoutAccount(nextBindings, destination.id());
        for (PhysicalStackBinding binding : remainingSource) if (nextBindings.put(binding.id(), binding) != null) throw new IllegalArgumentException("observed source binding identity is already live");
        for (PhysicalStackBinding binding : destinationBindings) if (nextBindings.put(binding.id(), binding) != null) throw new IllegalArgumentException("observed destination binding identity is already live");
        return new FungibleResourceLedger(this, lots, claims, nextAccounts, nextBindings);
    }

    /** Changes canonical lot lineage while retaining total resource quantity and all reservations. */
    public FungibleResourceLedger split(SubjectId accountId, SubjectId sourceLotId, ResourceLot child, int quantity) {
        CustodyAccount account = requireAccount(accountId); ResourceLot source = requireLot(sourceLotId);
        requireNoPhysicalBinding(account.id(), "split");
        if (lots.containsKey(child.id()) || !source.economicOwnerId().equals(child.economicOwnerId()) || !source.itemKind().equals(child.itemKind())
                || !source.provenance().equals(child.provenance()) || child.quantity() != quantity || quantity < 1 || quantity >= source.quantity()
                || !source.splitChild(child.id(), quantity).equals(child) || account.lotQuantities().getOrDefault(sourceLotId, 0) < quantity) {
            throw new IllegalArgumentException("fungible lot split is not an exact lineage-preserving account mutation");
        }
        Map<SubjectId, ResourceLot> nextLots = new HashMap<>(lots); nextLots.put(sourceLotId, source.withQuantity(source.quantity() - quantity)); nextLots.put(child.id(), child);
        Map<SubjectId, Integer> nextQuantities = new HashMap<>(account.lotQuantities()); nextQuantities.merge(sourceLotId, -quantity, Integer::sum); nextQuantities.put(child.id(), quantity);
        return withAccount(account.withQuantities(nextQuantities, account.claimQuantities()), claims, bindings, nextLots);
    }

    /** Merges two co-located interchangeable lots into fresh bounded lineage without changing any allocation. */
    public FungibleResourceLedger merge(SubjectId accountId, SubjectId leftId, SubjectId rightId, ResourceLot merged) {
        CustodyAccount account = requireAccount(accountId); ResourceLot left = requireLot(leftId); ResourceLot right = requireLot(rightId);
        requireNoPhysicalBinding(account.id(), "merge");
        if (leftId.equals(rightId) || lots.containsKey(merged.id()) || !left.economicOwnerId().equals(right.economicOwnerId())
                || !left.itemKind().equals(right.itemKind()) || !left.provenance().equals(right.provenance())
                || !merged.economicOwnerId().equals(left.economicOwnerId()) || !merged.itemKind().equals(left.itemKind())
                || !merged.provenance().equals(left.provenance()) || merged.quantity() != left.quantity() + right.quantity()
                || account.lotQuantities().getOrDefault(leftId, 0) != left.quantity() || account.lotQuantities().getOrDefault(rightId, 0) != right.quantity()) {
            throw new IllegalArgumentException("fungible lot merge is not an exact co-located mutation");
        }
        Map<SubjectId, ResourceLot> nextLots = new HashMap<>(lots); nextLots.remove(leftId); nextLots.remove(rightId); nextLots.put(merged.id(), merged);
        Map<SubjectId, Integer> nextQuantities = new HashMap<>(account.lotQuantities()); nextQuantities.remove(leftId); nextQuantities.remove(rightId); nextQuantities.put(merged.id(), merged.quantity());
        return withAccount(account.withQuantities(nextQuantities, account.claimQuantities()), claims, bindings, nextLots);
    }

    /** Replaces only one account's current HOT stack layout after a matching fenced observation. */
    public FungibleResourceLedger rebind(SubjectId accountId, long authorityEpoch, List<PhysicalStackBinding> replacements) {
        CustodyAccount account = requireAccount(accountId); Objects.requireNonNull(replacements, "physical binding replacements");
        if (replacements.isEmpty() || replacements.stream().anyMatch(binding -> !binding.accountId().equals(accountId) || binding.authorityEpoch() != authorityEpoch)) {
            throw new IllegalArgumentException("physical bindings do not match their current custody authority");
        }
        if (bindings.values().stream().anyMatch(binding -> binding.accountId().equals(accountId) && binding.authorityEpoch() != authorityEpoch)) {
            throw new IllegalArgumentException("physical bindings are stale for the current custody authority");
        }
        Map<SubjectId, PhysicalStackBinding> next = new HashMap<>(bindings);
        bindings.values().stream().filter(binding -> binding.accountId().equals(account.id())).map(PhysicalStackBinding::id).forEach(next::remove);
        for (PhysicalStackBinding binding : replacements) {
            if (next.put(binding.id(), binding) != null) throw new IllegalArgumentException("physical stack binding identity is already live");
        }
        return new FungibleResourceLedger(this, lots, claims, accounts, next);
    }

    /** Releases only the current epoch after its durable physical checkpoint; a stale lease cannot reopen COLD spending. */
    public FungibleResourceLedger releaseBindings(SubjectId accountId, long authorityEpoch) {
        requireAccount(accountId);
        List<PhysicalStackBinding> current = bindings.values().stream().filter(binding -> binding.accountId().equals(accountId)).toList();
        if (current.isEmpty() || current.stream().anyMatch(binding -> binding.authorityEpoch() != authorityEpoch)) {
            throw new IllegalArgumentException("physical custody release does not match the current authority epoch");
        }
        Map<SubjectId, PhysicalStackBinding> next = FungibleBindingRepartition.withoutAccount(bindings, accountId);
        return new FungibleResourceLedger(this, lots, claims, accounts, next);
    }

    /**
     * Records the one durable canonical-first player-save gap for a freshly observed player
     * handoff.  This token is not a generic restart repair permission: it is meaningful only
     * while this exact HOT binding still owns the exact player slot.
     */
    public FungibleResourceLedger fenceUnresolvedPlayerSave(SubjectId accountId, String fence) {
        CustodyAccount account = requireAccount(accountId);
        if (!(account.custody() instanceof ResourceCustody.Player player) || fence == null || fence.isEmpty()) {
            throw new IllegalArgumentException("player save fence requires one player custody account");
        }
        List<PhysicalStackBinding> current = bindings.values().stream().filter(binding -> binding.accountId().equals(accountId)).toList();
        if (current.size() != 1 || !(current.getFirst().address() instanceof PhysicalStackAddress.PlayerSlot slot)
                || !slot.playerId().equals(player.playerId()) || !current.getFirst().playerSaveFence().isEmpty()) {
            throw new IllegalArgumentException("player save fence requires one unfenced current player binding");
        }
        PhysicalStackBinding prior = current.getFirst();
        PhysicalStackBinding fenced = new PhysicalStackBinding(prior.id(), prior.accountId(), prior.address(), prior.authorityEpoch(),
                prior.itemKind(), prior.lotQuantities(), prior.claimQuantities(), fence);
        Map<SubjectId, PhysicalStackBinding> next = new HashMap<>(bindings); next.put(fenced.id(), fenced);
        return new FungibleResourceLedger(this, lots, claims, accounts, next);
    }

    /** A typed destruction sink removes only the named custody portions; nothing is rolled back or minted. */
    public FungibleResourceLedger destroy(SubjectId accountId, Map<SubjectId, Integer> lotQuantities, Map<SubjectId, Integer> claimQuantities) {
        CustodyAccount account = requireAccount(accountId); requireSubset(account.lotQuantities(), lotQuantities, "destruction lots");
        requireNoPhysicalBinding(account.id(), "destroy");
        requireOptionalSubset(account.claimQuantities(), claimQuantities, "destruction claims");
        if (!claimQuantities.isEmpty() && sum(lotQuantities) != sum(claimQuantities)) throw new IllegalArgumentException("claimed destruction must consume the same exact quantity");
        var nextLots = lots; var nextClaims = claims;
        for (var entry : lotQuantities.entrySet()) {
            var id = entry.getKey(); ResourceLot lot = requireLot(id); int remaining = lot.quantity() - entry.getValue();
            nextLots = remaining == 0 ? ImmutableLookupMap.withoutEntry(nextLots, id)
                    : ImmutableLookupMap.withEntry(nextLots, id, lot.withQuantity(remaining));
        }
        for (var entry : claimQuantities.entrySet()) {
            var id = entry.getKey(); ClaimAllocation claim = claims.get(id); int remaining = claim.quantity() - entry.getValue();
            if (!claim.lotQuantities().isEmpty() && remaining != 0) throw new IllegalArgumentException("pinned claim cannot be partly destroyed");
            nextClaims = remaining == 0 ? ImmutableLookupMap.withoutEntry(nextClaims, id)
                    : ImmutableLookupMap.withEntry(nextClaims, id, claim.withQuantity(remaining));
        }
        Map<SubjectId, Integer> nextLotsAtAccount = subtract(account.lotQuantities(), lotQuantities); Map<SubjectId, Integer> nextClaimsAtAccount = subtract(account.claimQuantities(), claimQuantities);
        var nextAccounts = nextLotsAtAccount.isEmpty() ? ImmutableLookupMap.withoutEntry(accounts, account.id())
                : ImmutableLookupMap.withEntry(accounts, account.id(), account.withQuantities(nextLotsAtAccount, nextClaimsAtAccount));
        // requireNoPhysicalBinding above proved this account has no address to remove.
        return new FungibleResourceLedger(this, nextLots, nextClaims, nextAccounts, bindings);
    }

    /** Consumes a claimed HOT portion and atomically replaces its observed remaining layout. */
    public FungibleResourceLedger destroyObserved(SubjectId accountId, long authorityEpoch, Map<SubjectId, Integer> lotQuantities,
                                                  Map<SubjectId, Integer> claimQuantities, List<FungiblePhysicalObservation.Stack> remaining) {
        return FungibleObservedStockTransitions.destroy(this, accountId, authorityEpoch,
                lotQuantities, claimQuantities, remaining);
    }

    /** Owner-authorized machine/resource sink over unclaimed stock, not an external withdrawal. */
    public FungibleResourceLedger consumeUnclaimedObserved(SubjectId accountId, long authorityEpoch,
            Map<SubjectId, Integer> portions, List<FungiblePhysicalObservation.Stack> remaining) {
        var account = requireAccount(accountId);
        requireSubset(account.lotQuantities(), portions, "unclaimed consumption");
        for (var entry : portions.entrySet()) {
            int reserved = account.claimQuantities().keySet().stream().map(claims::get)
                    .mapToInt(claim -> claim.lotQuantities().getOrDefault(entry.getKey(), 0)).sum();
            if (account.lotQuantities().get(entry.getKey()) - reserved < entry.getValue())
                throw new IllegalArgumentException("unclaimed consumption would spend reserved resources");
        }
        var reduced = releaseBindings(accountId, authorityEpoch).destroy(accountId, portions, Map.of());
        if (!reduced.accounts().containsKey(accountId)) {
            if (!remaining.isEmpty()) throw new IllegalArgumentException("consumed empty account retains physical stock");
            return reduced;
        }
        return reduced.rebind(accountId, authorityEpoch, FungiblePhysicalObservation.bind(reduced, accountId, authorityEpoch, remaining));
    }

    /**
     * Accounts an observed external stock exit after the owning process has released every
     * affected claim. Unlike recipe consumption, no claim or player-inventory binding is
     * required: the physically witnessed container remainder is the postcondition. This
     * method never guesses that an unexplained layout delta was caused by a player.
     */
    public FungibleResourceLedger departObserved(SubjectId accountId, long authorityEpoch,
                                                 Map<SubjectId, Integer> departedLots,
                                                 List<FungiblePhysicalObservation.Stack> remaining) {
        return FungibleObservedStockTransitions.depart(this, accountId, authorityEpoch,
                departedLots, remaining);
    }

    /**
     * Accepts an observed player contribution into one already-owned HOT depot. The new
     * lot is a settlement gift, not a resurrection of a previously withdrawn lot; its fresh
     * identity and economic owner are checked before the complete post-click layout is bound.
     */
    public FungibleResourceLedger contributeObserved(SubjectId accountId, SubjectId containerId, long authorityEpoch,
                                                     ResourceLot contribution,
                                                     List<FungiblePhysicalObservation.Stack> observed) {
        return contributeObserved(accountId, new ResourceCustody.Container(containerId), authorityEpoch, contribution, observed);
    }
    public FungibleResourceLedger contributeObserved(SubjectId accountId, ResourceCustody.Container holder, long authorityEpoch,
            ResourceLot contribution, List<FungiblePhysicalObservation.Stack> observed) {
        return FungibleObservedStockTransitions.contribute(this, accountId, holder, authorityEpoch,
                contribution, observed);
    }

    /**
     * Applies one declared COLD recipe inside its sole account.  The caller owns recipe
     * eligibility; this ledger only proves that the named input custody and allocations are
     * consumed exactly before the one new output lot exists.
     */
    public FungibleResourceLedger transformCold(SubjectId accountId, Map<SubjectId, Integer> inputLots,
                                                Map<SubjectId, Integer> inputClaims, ResourceLot output) {
        CustodyAccount account = requireAccount(accountId); Objects.requireNonNull(output, "recipe output lot");
        requireNoPhysicalBinding(account.id(), "recipe transformation");
        requireSubset(account.lotQuantities(), inputLots, "recipe input lots");
        requireOptionalSubset(account.claimQuantities(), inputClaims, "recipe input claims");
        requireClaimsCoveredByLots(inputLots, inputClaims, "recipe transformation");
        // Accounting conserves the declared input delta, not the number of unlike
        // items. The recipe owner validates its conversion ratio before this atomic
        // consume/create boundary (three ingredients need not make three products).
        if (lots.containsKey(output.id()) || inputLots.isEmpty()) {
            throw new IllegalArgumentException("transformation needs consumed inputs and a fresh output identity");
        }
        if (inputLots.entrySet().stream().map(entry -> requireLot(entry.getKey()).economicOwnerId()).distinct().count() != 1
                || !requireLot(inputLots.keySet().iterator().next()).economicOwnerId().equals(output.economicOwnerId())) {
            throw new IllegalArgumentException("recipe transformation crosses economic ownership");
        }
        if (!inputClaims.isEmpty() && sum(inputClaims) != sum(inputLots)) {
            throw new IllegalArgumentException("recipe transformation leaves a claimed input portion behind");
        }
        Map<SubjectId, ResourceLot> nextLots = new HashMap<>(lots);
        inputLots.forEach((id, quantity) -> {
            ResourceLot lot = requireLot(id); int remaining = lot.quantity() - quantity;
            if (remaining == 0) nextLots.remove(id); else nextLots.put(id, lot.withQuantity(remaining));
        });
        nextLots.put(output.id(), output);
        Map<SubjectId, ClaimAllocation> nextClaims = new HashMap<>(claims);
        inputClaims.forEach((id, quantity) -> {
            ClaimAllocation claim = claims.get(id); int remaining = claim.quantity() - quantity;
            if (!claim.lotQuantities().isEmpty() && (remaining != 0 || !claim.lotQuantities().equals(inputLots))) {
                throw new IllegalArgumentException("pinned recipe claim must consume its complete exact lot map");
            }
            if (remaining == 0) nextClaims.remove(id);
            else nextClaims.put(id, claim.withQuantity(remaining));
        });
        Map<SubjectId, Integer> nextAccountLots = subtract(account.lotQuantities(), inputLots);
        nextAccountLots.put(output.id(), output.quantity());
        Map<SubjectId, Integer> nextAccountClaims = subtract(account.claimQuantities(), inputClaims);
        Map<SubjectId, CustodyAccount> nextAccounts = new HashMap<>(accounts);
        nextAccounts.put(account.id(), account.withQuantities(nextAccountLots, nextAccountClaims));
        return new FungibleResourceLedger(this, nextLots, nextClaims, nextAccounts, bindings);
    }

    /** Different logical compartments may share a physical machine; stock and title still have one ledger. */
    public FungibleResourceLedger transformCold(SubjectId inputAccount, Map<SubjectId, Integer> inputLots,
            Map<SubjectId, Integer> inputClaims, ResourceLot output, SubjectId outputAccount, ResourceCustody outputCustody) {
        return FungibleRecipeTransitions.between(this, inputAccount, inputLots, inputClaims, output, outputAccount, outputCustody);
    }

    /**
     * Records an observed recipe result under the same physical epoch. Intermediate immutable
     * values are private to this transition: no released account is published and neither the
     * recipe nor the adapter may spend its stock between consumption and rebinding.
     * The caller supplies the complete actual post-effect layout, not a projected replacement.
     */
    public FungibleResourceLedger transformObserved(SubjectId accountId, long authorityEpoch,
                                                     Map<SubjectId, Integer> inputLots, Map<SubjectId, Integer> inputClaims,
                                                     ResourceLot output, List<FungiblePhysicalObservation.Stack> observed) {
        if (inputClaims.isEmpty() || sum(inputClaims) != sum(inputLots)) {
            throw new IllegalArgumentException("observed recipe requires its complete claimed input portion");
        }
        FungibleResourceLedger transformed = releaseBindings(accountId, authorityEpoch)
                .transformCold(accountId, inputLots, inputClaims, output);
        return transformed.rebind(accountId, authorityEpoch,
                FungiblePhysicalObservation.bind(transformed, accountId, authorityEpoch, observed));
    }

    public int totalQuantity(SubjectId owner, String kind) {
        return lots.values().stream().filter(lot -> lot.economicOwnerId().equals(owner) && lot.itemKind().equals(kind)).mapToInt(ResourceLot::quantity).sum();
    }

    private ResourceLot requireLot(SubjectId id) { ResourceLot lot = lots.get(Objects.requireNonNull(id, "resource lot")); if (lot == null) throw new IllegalArgumentException("unknown resource lot"); return lot; }
    private CustodyAccount requireAccount(SubjectId id) { CustodyAccount account = accounts.get(Objects.requireNonNull(id, "custody account")); if (account == null) throw new IllegalArgumentException("unknown custody account"); return account; }

    /** Current unclaimed balance under the same owner/kind rule used by reservation. */
    public int unclaimedQuantity(SubjectId accountId, SubjectId economicOwnerId, String itemKind) {
        return unclaimedQuantity(requireAccount(accountId), economicOwnerId, itemKind);
    }

    private int unclaimedQuantity(CustodyAccount account, SubjectId economicOwnerId, String itemKind) {
        return FungibleResourceReadIndex.available(this, account.id(), economicOwnerId, itemKind);
    }

    private Reservation reserve(CustodyAccount account, ClaimAllocation claim) {
        if (claims.containsKey(claim.id()) || account.claimQuantities().containsKey(claim.id())
                || unclaimedQuantity(account, claim.economicOwnerId(), claim.itemKind()) < claim.quantity()) {
            throw new IllegalArgumentException("claim allocation is not backed by one exact account balance");
        }
        Map<SubjectId, ClaimAllocation> nextClaims = ImmutableLookupMap.withEntry(claims, claim.id(), claim);
        Map<SubjectId, Integer> quantities = new HashMap<>(account.claimQuantities()); quantities.put(claim.id(), claim.quantity());
        return new Reservation(account.withQuantities(account.lotQuantities(), quantities), nextClaims);
    }
    private FungibleResourceLedger withAccount(CustodyAccount account, Map<SubjectId, ClaimAllocation> nextClaims, Map<SubjectId, PhysicalStackBinding> nextBindings) { return withAccount(account, nextClaims, nextBindings, lots); }
    private FungibleResourceLedger withAccount(CustodyAccount account, Map<SubjectId, ClaimAllocation> nextClaims, Map<SubjectId, PhysicalStackBinding> nextBindings, Map<SubjectId, ResourceLot> nextLots) {
        return new FungibleResourceLedger(this, nextLots, nextClaims, ImmutableLookupMap.withEntry(accounts, account.id(), account), nextBindings);
    }
    /** One exact source/destination update; unchanged world accounts retain their immutable pages and delta proof. */
    private Map<SubjectId, CustodyAccount> transferredAccounts(CustodyAccount from, Map<SubjectId, Integer> remainingLots,
            Map<SubjectId, Integer> remainingClaims, CustodyAccount destination) {
        var next = remainingLots.isEmpty() ? ImmutableLookupMap.withoutEntry(accounts, from.id())
                : ImmutableLookupMap.withEntry(accounts, from.id(), from.withQuantities(remainingLots, remainingClaims));
        return ImmutableLookupMap.withEntry(next, destination.id(), destination);
    }
    private void requireNoPhysicalBinding(SubjectId accountId, String operation) {
        if (bindings.values().stream().anyMatch(binding -> binding.accountId().equals(accountId))) {
            throw new IllegalStateException("fungible " + operation + " is fenced by active physical custody");
        }
    }
    private static CustodyAccount accountWithAdded(CustodyAccount account, Map<SubjectId, Integer> lots, Map<SubjectId, Integer> claims) {
        Map<SubjectId, Integer> nextLots = new HashMap<>(account.lotQuantities()); lots.forEach((id, quantity) -> nextLots.merge(id, quantity, Integer::sum));
        Map<SubjectId, Integer> nextClaims = new HashMap<>(account.claimQuantities()); claims.forEach((id, quantity) -> nextClaims.merge(id, quantity, Integer::sum));
        return account.withQuantities(nextLots, nextClaims);
    }
    void requireClaimsCoveredByLots(Map<SubjectId, Integer> lotQuantities, Map<SubjectId, Integer> claimQuantities,
                                            String operation) {
        claimQuantities.forEach((claimId, claimQuantity) -> {
            ClaimAllocation claim = claims.get(claimId);
            int compatible = lotQuantities.entrySet().stream().filter(entry -> {
                ResourceLot lot = requireLot(entry.getKey());
                return lot.economicOwnerId().equals(claim.economicOwnerId()) && lot.itemKind().equals(claim.itemKind());
            }).mapToInt(Map.Entry::getValue).sum();
            if (compatible < claimQuantity) throw new IllegalArgumentException(operation + " has a claim without matching resource lots");
        });
    }
    private static Map<SubjectId, Integer> subtract(Map<SubjectId, Integer> source, Map<SubjectId, Integer> removed) {
        Map<SubjectId, Integer> next = new HashMap<>(source); removed.forEach((id, quantity) -> { int remaining = next.get(id) - quantity; if (remaining == 0) next.remove(id); else next.put(id, remaining); }); return next;
    }
    private static int sum(Map<SubjectId, Integer> quantities) { return quantities.values().stream().mapToInt(Integer::intValue).sum(); }
    private record Reservation(CustodyAccount account, Map<SubjectId, ClaimAllocation> claims) { }
}
