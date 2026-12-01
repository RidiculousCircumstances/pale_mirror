package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.List;
import java.util.Objects;

/** Personal resource custody survives an activity switch. Job claims and physical slots stay separate. */
public final class ActorCarriedResources {
    /** One physical stack is a carrying boundary, never a work-completion criterion. */
    public static final int MAX_STACK_ITEMS = 64;
    public static final int MAX_STACK_ACCOUNTS = 10;
    private ActorCarriedResources() { }

    /** The resource ledger, not the activity scene or body fence, owns this binding's epoch. */
    public static PhysicalStackBinding requireBinding(FungibleResourceLedger ledger, SubjectId actorId,
                                                       SubjectId accountId, FungiblePhysicalObservation.Stack observed) {
        Objects.requireNonNull(ledger); Objects.requireNonNull(actorId); Objects.requireNonNull(accountId);
        Objects.requireNonNull(observed);
        CustodyAccount account = ledger.accounts().get(accountId);
        var bindings = FungibleBindingReadIndex.forAccount(ledger, accountId);
        if (!(observed.address() instanceof PhysicalStackAddress.ActorStack stack) || !stack.actorId().equals(actorId)
                || account == null || !account.custody().equals(new ResourceCustody.Actor(actorId))
                || bindings.size() != 1)
            throw new IllegalArgumentException("carried stack lacks its exact actor account and sole binding");
        var binding = bindings.getFirst();
        if (!binding.address().equals(observed.address()) || !binding.itemKind().equals(observed.itemKind())
                || binding.quantity() != observed.quantity()
                || !binding.lotQuantities().equals(account.lotQuantities())
                || !binding.claimQuantities().equals(account.claimQuantities()))
            throw new IllegalArgumentException("carried stack disagrees with its current resource binding");
        return binding;
    }

    /** A positive saved-body vacancy retires only that incarnation's personal
     * bindings. Absence of a body or a new activity is never sufficient. */
    public static FungibleResourceLedger releaseSavedBindings(FungibleResourceLedger resources, SubjectId account,
            io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState body,
            io.farfrontier.palemirror.frontier.v3.model.ownership.ActorColdTravel.Vacancy vacancy) {
        vacancy.require(body.body());
        if (body.travel().isPresent()) throw new IllegalArgumentException("COLD resource mutation cannot occur in transit");
        var bindings = resources.bindingsAtAccount(account); if (bindings.isEmpty()) return resources;
        var actor = body.body().owner().subject();
        if (vacancy.kind() != io.farfrontier.palemirror.frontier.v3.model.ownership.ActorColdTravel.Vacancy.Kind.FENCED_SAVED
                || bindings.stream().anyMatch(binding -> binding.authorityEpoch() != vacancy.physicalEpoch()
                    || !(binding.address() instanceof PhysicalStackAddress.ActorStack stack) || !stack.actorId().equals(actor)
                    || !stack.entityId().equals(io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId.entityId(vacancy.owner().world(), actor))))
            throw new IllegalArgumentException("COLD resource mutation cannot release a live or foreign body presentation");
        return resources.releaseBindings(account, vacancy.physicalEpoch());
    }
    /** The caller supplies the actor's declared mobile compartment. Saved body
     * custody, rather than lack of an entity, permits its old layout to retire. */
    public static FungibleResourceLedger releaseSavedAttachedBindings(FungibleResourceLedger resources, SubjectId account,
            io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyOwnerState body,
            io.farfrontier.palemirror.frontier.v3.model.ownership.ActorColdTravel.Vacancy vacancy, SubjectId container) {
        vacancy.require(body.body());
        if (body.travel().isPresent() || body.body().location().kind() != ActorKind.PACK_ANIMAL)
            throw new IllegalArgumentException("attached COLD interaction requires its stationary pack body");
        var retained = resources.accounts().get(account);
        if (retained != null && !retained.custody().equals(new ResourceCustody.Container(container)))
            throw new IllegalArgumentException("attached COLD account belongs to another compartment");
        var bindings = resources.bindingsAtAccount(account); if (bindings.isEmpty()) return resources;
        if (vacancy.kind() != io.farfrontier.palemirror.frontier.v3.model.ownership.ActorColdTravel.Vacancy.Kind.FENCED_SAVED
                || bindings.stream().map(PhysicalStackBinding::authorityEpoch).distinct().count() != 1
                || bindings.stream().anyMatch(binding -> binding.authorityEpoch() > vacancy.physicalEpoch()
                    || !(binding.address() instanceof PhysicalStackAddress.ContainerSlot slot) || !slot.slot().containerId().equals(container)))
            throw new IllegalArgumentException("attached COLD interaction cannot retire live or foreign stock");
        // A reconstructed body can leave again before the background layout
        // catches up. Its positive saved vacancy fences every older incarnation
        // of this same body. Departure already compared the complete inventory;
        // waiting for a now-absent live body would strand otherwise valid cargo.
        return resources.releaseBindings(account, bindings.getFirst().authorityEpoch());
    }

    /** Quantity in one exact homogeneous stack account, not in another actor or a work-area counter. */
    public static int stackQuantity(FungibleResourceLedger ledger, SubjectId actorId, SubjectId accountId,
                                     SubjectId economicOwnerId, String itemKind) {
        Objects.requireNonNull(ledger); Objects.requireNonNull(actorId); Objects.requireNonNull(accountId);
        Objects.requireNonNull(economicOwnerId); Objects.requireNonNull(itemKind);
        CustodyAccount account = ledger.accounts().get(accountId);
        if (account == null) return 0;
        if (!account.custody().equals(new ResourceCustody.Actor(actorId)))
            throw new IllegalArgumentException("stack quantity has a foreign physical custodian");
        int quantity = 0;
        for (var entry : account.lotQuantities().entrySet()) {
            ResourceLot lot = ledger.lots().get(entry.getKey());
            if (lot == null || !lot.economicOwnerId().equals(economicOwnerId) || !lot.itemKind().equals(itemKind))
                throw new IllegalArgumentException("stack quantity has foreign resource identity or ownership");
            quantity = Math.addExact(quantity, entry.getValue());
        }
        if (quantity > MAX_STACK_ITEMS) throw new IllegalArgumentException("stack account exceeds bounded carrying capacity");
        return quantity;
    }

    public record Presentation(SubjectId actorId, SubjectId accountId, ActorItemSlot slot) {
        public Presentation {
            Objects.requireNonNull(actorId, "carrying actor");
            Objects.requireNonNull(accountId, "carried account");
            Objects.requireNonNull(slot, "carried presentation slot");
        }
        public CustodyAccount requireAccount(FungibleResourceLedger ledger) {
            CustodyAccount account = ledger.accounts().get(accountId);
            if (account == null || !account.custody().equals(new ResourceCustody.Actor(actorId)))
                throw new IllegalArgumentException("carried presentation has no exact actor custody");
            if (account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() > MAX_STACK_ITEMS
                    || account.lotQuantities().keySet().stream().map(id -> ledger.lots().get(id).itemKind())
                        .distinct().count() != 1)
                throw new IllegalArgumentException("carried presentation must represent one bounded stack");
            return account;
        }
    }

    public static List<CustodyAccount> accounts(FungibleResourceLedger ledger, SubjectId actorId) {
        Objects.requireNonNull(ledger); Objects.requireNonNull(actorId);
        return FungibleResourceReadIndex.actorAccounts(ledger, actorId);
    }

    /** Shared admission query; personal stock is not itself an exclusive work claim. */
    public static boolean canAddAccount(FungibleResourceLedger ledger, SubjectId actorId, SubjectId accountId) {
        Objects.requireNonNull(ledger); Objects.requireNonNull(actorId); Objects.requireNonNull(accountId);
        return !ledger.accounts().containsKey(accountId) && accounts(ledger, actorId).size() < MAX_STACK_ACCOUNTS;
    }

    /** Refill this exact personal account without claiming a second pocket.
     * A different actor, item, claim or presentation is never a merge target. */
    public static java.util.Optional<ActorItemSlot> refillSlot(FungibleResourceLedger ledger, SubjectId actor,
            SubjectId accountId, String item) {
        var account = ledger.accounts().get(accountId);
        if (account == null || !account.custody().equals(new ResourceCustody.Actor(actor))
                || !account.claimQuantities().isEmpty() || !(account.actorPresentation().orElse(null) instanceof ActorItemSlot.Pocket)
                || account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() >= MAX_STACK_ITEMS
                || account.lotQuantities().keySet().stream().anyMatch(id -> !ledger.lots().get(id).itemKind().equals(item)))
            return java.util.Optional.empty();
        return account.actorPresentation();
    }

    public static void requireNewAccountCapacity(FungibleResourceLedger ledger, SubjectId actorId, SubjectId accountId) {
        if (!canAddAccount(ledger, actorId, accountId))
            throw new IllegalArgumentException("actor resource account exists or carry capacity is exhausted");
    }

    static void validateCapacity(java.util.Collection<CustodyAccount> accounts) {
        var counts = new java.util.HashMap<SubjectId, Integer>();
        var occupied = new java.util.HashMap<SubjectId, java.util.Set<ActorItemSlot>>();
        for (CustodyAccount account : accounts) {
            if (account.custody() instanceof ResourceCustody.Actor actor
                    && counts.merge(actor.actorId(), 1, Integer::sum) > MAX_STACK_ACCOUNTS)
                throw new IllegalArgumentException("actor carry-account capacity exceeded");
            if (account.custody() instanceof ResourceCustody.Actor actor && account.actorPresentation().isPresent()
                    && !occupied.computeIfAbsent(actor.actorId(), ignored -> new java.util.HashSet<>())
                        .add(account.actorPresentation().orElseThrow()))
                throw new IllegalArgumentException("two personal accounts claim the same inventory presentation");
        }
    }
}
