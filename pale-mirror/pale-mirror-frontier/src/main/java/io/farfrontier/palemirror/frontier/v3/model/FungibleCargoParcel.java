package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import java.util.*;

/** Neutral handoff of one actual carried account between independent resource
 * owners. This is a retained custody preimage, never permission to create goods. */
public record FungibleCargoParcel(SubjectId delivery, SubjectId source, SubjectId recipient,
        CustodyAccount account, Map<SubjectId, ResourceLot> lots, List<PhysicalStackBinding> bindings, Optional<SubjectId> attachedActor) {
    public FungibleCargoParcel(SubjectId delivery, SubjectId source, SubjectId recipient, CustodyAccount account, Map<SubjectId, ResourceLot> lots, List<PhysicalStackBinding> bindings) {
        this(delivery, source, recipient, account, lots, bindings, Optional.empty());
    }
    public FungibleCargoParcel {
        Objects.requireNonNull(delivery); Objects.requireNonNull(source); Objects.requireNonNull(recipient); Objects.requireNonNull(account);
        lots = Map.copyOf(lots); bindings = List.copyOf(bindings);
        Objects.requireNonNull(attachedActor);
        boolean personal = account.custody() instanceof ResourceCustody.Actor && account.actorPresentation().isPresent() && attachedActor.isEmpty();
        boolean packed = account.custody() instanceof ResourceCustody.Container && account.actorPresentation().isEmpty() && attachedActor.isPresent();
        if (source.equals(recipient) || !personal && !packed
                || !account.claimQuantities().isEmpty() || account.lotQuantities().isEmpty() || account.lotQuantities().size() > 64
                || account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum() > 64
                || !lots.keySet().equals(account.lotQuantities().keySet()) || lots.values().stream().map(ResourceLot::itemKind).distinct().count() != 1
                || lots.values().stream().anyMatch(lot -> !lot.economicOwnerId().equals(recipient) || lot.quantity() != account.lotQuantities().get(lot.id())))
            throw new IllegalArgumentException("parcel lacks its exact one-stack actor custody and recipient title");
        // Also validates every retained physical address, epoch and lot total.
        new FungibleResourceLedger(lots, Map.of(), Map.of(account.id(), account), bindingMap(bindings));
    }
    public SubjectId actor() { return attachedActor.orElseGet(() -> ((ResourceCustody.Actor) account.custody()).actorId()); }
    public String item() { return lots.values().iterator().next().itemKind(); }
    public int quantity() { return account.lotQuantities().values().stream().mapToInt(Integer::intValue).sum(); }
    public record Detached(FungibleResourceLedger remaining, FungibleCargoParcel parcel) { }
    public static Detached detach(FungibleResourceLedger before, SubjectId delivery, ResourceTitleTransfer title) {
        return detach(before, delivery, title, Optional.empty());
    }
    public static Detached detach(FungibleResourceLedger before, SubjectId delivery, ResourceTitleTransfer title, Optional<SubjectId> attachedActor) {
        var prior = before.accounts().get(title.accountId());
        if (prior == null || !(prior.custody() instanceof ResourceCustody.Actor || attachedActor.isPresent() && prior.custody() instanceof ResourceCustody.Container)
                || !prior.lotQuantities().equals(title.portions())
                || !prior.claimQuantities().equals(Map.of(title.claimId(), title.quantity())))
            throw new IllegalArgumentException("handoff must retain the whole reserved carried account");
        var titled = before.transferTitle(title); var account = titled.accounts().get(prior.id());
        var contents = new HashMap<SubjectId, ResourceLot>();
        account.lotQuantities().forEach((id, count) -> contents.put(id, titled.lots().get(id)));
        var physical = titled.bindingsAtAccount(account.id());
        var parcel = new FungibleCargoParcel(delivery, title.sourceOwnerId(), title.destinationOwnerId(), account, contents, physical, attachedActor);
        var lots = new HashMap<>(titled.lots()); contents.keySet().forEach(lots::remove);
        var accounts = new HashMap<>(titled.accounts()); accounts.remove(account.id());
        var bindings = new HashMap<>(titled.bindings()); physical.forEach(binding -> bindings.remove(binding.id()));
        return new Detached(new FungibleResourceLedger(lots, titled.claims(), accounts, bindings), parcel);
    }
    /** Import requires the stock owner's separate retained admission and receipt
     * fence. This pure operation rejects overlap; it is not retry/idempotency policy. */
    public FungibleResourceLedger attach(FungibleResourceLedger receiver) {
        if (receiver.accounts().containsKey(account.id()) || !Collections.disjoint(receiver.lots().keySet(), lots.keySet())
                || bindings.stream().anyMatch(binding -> receiver.bindings().containsKey(binding.id())))
            throw new IllegalArgumentException("parcel duplicates existing custody, lot or physical binding");
        var nextLots = new HashMap<>(receiver.lots()); nextLots.putAll(lots);
        var nextAccounts = new HashMap<>(receiver.accounts()); nextAccounts.put(account.id(), account);
        var nextBindings = new HashMap<>(receiver.bindings()); nextBindings.putAll(bindingMap(bindings));
        return new FungibleResourceLedger(nextLots, receiver.claims(), nextAccounts, nextBindings);
    }
    private static Map<SubjectId, PhysicalStackBinding> bindingMap(List<PhysicalStackBinding> values) {
        var result = new HashMap<SubjectId, PhysicalStackBinding>();
        for (var value : values) if (result.putIfAbsent(value.id(), value) != null) throw new IllegalArgumentException("duplicate parcel binding");
        return result;
    }
}
