package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Resource-owned cross-stock continuations. One active parcel per consumer,
 * with its latest terminal receipt; old sequence retries cannot recreate goods. */
public record ResourceCargoState(Map<CanonicalOwnerId, Entry> entries) {
    public enum Phase {
        RESERVED(1), EXPORTED(2), IMPORTED(3), FINISHED(4), CANCELLED(5), LOST(6);
        private final int tag; Phase(int tag) { this.tag = tag; } public int tag() { return tag; }
        public static Phase require(int tag) { for (var p : values()) if (p.tag == tag) return p; throw new IllegalArgumentException("unknown cargo phase"); }
    }
    public record Entry(ResourceCargoChange.Admit admission, Phase phase, Optional<FungibleCargoParcel> parcel, ResourceCargoChange last) {
        public Entry {
            Objects.requireNonNull(admission); Objects.requireNonNull(phase); Objects.requireNonNull(parcel); Objects.requireNonNull(last);
            if (!last.permit().equals(admission.permit()) || last.role() != admission.role()
                    || (phase == Phase.EXPORTED || phase == Phase.IMPORTED) != parcel.isPresent()
                    || phase == Phase.EXPORTED && (admission.role() != ResourceCargoChange.Role.SOURCE || parcel.isEmpty())
                    || phase == Phase.IMPORTED && (admission.role() != ResourceCargoChange.Role.DESTINATION || parcel.isEmpty()))
                throw new IllegalArgumentException("cargo continuation changed its exact admission or role");
        }
        public ResourceCargoPermit permit() { return admission.permit(); }
    }
    public ResourceCargoState {
        entries = Map.copyOf(entries);
        if (entries.size() > SimulationCapacity.MAX_SETTLEMENTS || entries.entrySet().stream().anyMatch(e -> !e.getKey().equals(e.getValue().permit().carrier().controller())))
            throw new IllegalArgumentException("cargo owner receipt retention bound or foreign consumer");
    }
    public static ResourceCargoState fresh() { return new ResourceCargoState(Map.of()); }
    public boolean accepted(ResourceCargoChange change) {
        var entry = entries.get(change.operation().producer());
        return entry != null && entry.last().equals(change);
    }
    public boolean permits(ResourceStockChange.Borrow access) {
        var entry = entries.get(access.client());
        return entry != null && (entry.phase() == Phase.IMPORTED || entry.admission().role() == ResourceCargoChange.Role.SOURCE && entry.phase() == Phase.RESERVED)
                && entry.permit().carrier().equals(access.activity());
    }
    public boolean permits(ResourceStockChange.Borrow access, ActorResourceItemOrder instruction) {
        var entry = entries.get(access.client());
        if (!permits(access) || !(instruction instanceof ActorContainerItemOrder order) || !(order.portion() instanceof ActorContainerItemOrder.Portion.Fungible portion)) return false;
        var permit = entry.permit();
        if (entry.admission().role() == ResourceCargoChange.Role.SOURCE) return entry.phase() == Phase.RESERVED
                && order.direction() == ActorContainerItemOrder.Direction.TAKE && order.station().equals(permit.pickup().station()) && order.containerEndpoint().containerId().equals(permit.pickup().containerId())
                && portion.sourceAccountId().equals(permit.sourceAccount()) && portion.destinationAccountId().equals(permit.cargoAccount())
                && portion.lotQuantities().equals(permit.claim().lotQuantities()) && portion.claimId().equals(Optional.of(permit.claim().id()));
        return entry.phase() == Phase.IMPORTED && order.direction() == ActorContainerItemOrder.Direction.PLACE
                && order.station().equals(permit.receiving().station()) && order.containerEndpoint().containerId().equals(permit.receiving().containerId())
                && portion.destinationAccountId().equals(ContainerResourceAccounts.id((ResourceCustody.Container) permit.receiving().custody())) && portion.sourceAccountId().equals(permit.cargoAccount())
                && portion.claimId().equals(Optional.of(permit.claim().id())) && portion.lotQuantities().equals(entry.parcel().orElseThrow().account().lotQuantities());
    }
    /** Exact future custody participants must survive a body fatality captured
     * before account export/import finishes. They are declarations, not a
     * second inventory or a claim that the handoff has already happened. */
    public Set<CanonicalOwnerId> retainedCustodians(SubjectId actor) {
        var owners = new HashSet<CanonicalOwnerId>();
        for (var entry : entries.values()) if (entry.permit().actor().equals(actor)
                && entry.admission().role() == ResourceCargoChange.Role.SOURCE && (entry.phase() == Phase.RESERVED || entry.phase() == Phase.EXPORTED)) {
            owners.add(entry.permit().source()); owners.add(entry.permit().destination());
        }
        return Set.copyOf(owners);
    }
    /** Admission already makes the source a participant in body mode changes:
     * its private COLD preparation pin can precede the first carried account. */
    public Set<SubjectId> carriers() {
        return entries.values().stream().filter(entry -> entry.phase() == Phase.RESERVED || entry.phase() == Phase.EXPORTED || entry.phase() == Phase.IMPORTED)
                .map(entry -> entry.permit().actor()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public Set<SubjectId> pinnedActors() {
        return entries.values().stream().filter(e -> e.phase() == Phase.EXPORTED).map(e -> e.permit().actor()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    }
    public record Applied(ResourceCargoState cargo, FungibleResourceLedger resources) { }
    public Applied apply(ResourceStockState state, ResourceCargoChange change) {
        var key = change.operation().producer(); var old = entries.get(key); var resources = state.resources(); Entry next;
        if (state.access().containsKey(key) || state.pending().containsKey(key)) throw new IllegalArgumentException("cargo handoff waits for the consumer's inventory interaction to close");
        if (change instanceof ResourceCargoChange.Admit admit) {
            if (old != null && (old.phase() != Phase.FINISHED && old.phase() != Phase.CANCELLED && old.phase() != Phase.LOST || old.admission().operation().sequence() >= admit.operation().sequence()))
                throw new IllegalArgumentException("cargo consumer still holds an admission or repeated its retired sequence");
            var permit = admit.permit();
            if (admit.role() == ResourceCargoChange.Role.SOURCE) {
                var account = resources.accounts().get(permit.sourceAccount());
                if (account == null || !account.custody().equals(permit.pickup().custody()) || !state.nativeEffects().available(Set.of(account.id()))
                        || state.pending().values().stream().anyMatch(p -> p.request().accounts().contains(account.id())))
                    throw new IllegalArgumentException("cargo reservation conflicts with its exact source or an outstanding inventory effect");
                var physical = resources.bindingsAtAccount(permit.sourceAccount());
                resources = physical.isEmpty() ? resources.reserve(permit.claim(), permit.sourceAccount())
                        : resources.reserveBound(permit.claim(), permit.sourceAccount(), physical.getFirst().authorityEpoch());
            }
            next = new Entry(admit, Phase.RESERVED, Optional.empty(), change);
        } else {
            if (old == null || old.admission().role() != change.role()) throw new IllegalArgumentException("cargo transition lost its exact admission role");
            if (change instanceof ResourceCargoChange.Retarget retarget) {
                if (old.phase() != Phase.IMPORTED || !old.permit().receiving().equals(retarget.previous())
                        || !old.permit().withReceiving(retarget.permit().receiving()).equals(retarget.permit())
                        || retarget.operation().sequence() <= (old.last() instanceof ResourceCargoChange.Retarget ? old.last().operation().sequence() : 0))
                    throw new IllegalArgumentException("cargo receiver replacement changed its retained goods or source");
                var admission = new ResourceCargoChange.Admit(old.admission().target(), old.admission().operation(), retarget.permit(), old.admission().role());
                next = new Entry(admission, old.phase(), old.parcel(), change);
                return new Applied(new ResourceCargoState(ImmutableLookupMap.withEntry(entries, key, next)), resources);
            }
            if (change instanceof ResourceCargoChange.Rebind rebound) {
                if (old.permit().carrier().execution().generation() != rebound.previousGeneration()
                        || !old.permit().withCarrier(rebound.permit().carrier()).equals(rebound.permit())) throw new IllegalArgumentException("cargo resumption changed its retained obligation");
                var admission = new ResourceCargoChange.Admit(old.admission().target(), old.admission().operation(), rebound.permit(), old.admission().role());
                next = new Entry(admission, old.phase(), old.parcel(), change);
                return new Applied(new ResourceCargoState(ImmutableLookupMap.withEntry(entries, key, next)), resources);
            }
            if (!old.permit().equals(change.permit())) throw new IllegalArgumentException("cargo transition changed its retained permit");
            switch (change) {
                case ResourceCargoChange.Export export -> {
                    if (old.phase() != Phase.RESERVED || !state.nativeEffects().available(Set.of(export.permit().cargoAccount()))
                            || state.pending().values().stream().anyMatch(value -> value.request().accounts().contains(export.permit().cargoAccount())))
                        throw new IllegalArgumentException("cargo source is not reserved or its physical interaction is still open");
                    var detached = FungibleCargoParcel.detach(resources, export.permit().delivery(), export.permit().title(resources)); resources = detached.remaining();
                    next = new Entry(old.admission(), Phase.EXPORTED, Optional.of(detached.parcel()), change);
                }
                case ResourceCargoChange.Import arrival -> {
                    if (old.phase() != Phase.RESERVED) throw new IllegalArgumentException("cargo destination is not awaiting its retained parcel");
                    resources = arrival.parcel().attach(resources);
                    var claim = new ClaimAllocation(old.permit().claim().id(), old.permit().claim().claimantId(), old.permit().destination().subject(),
                            arrival.parcel().item(), arrival.parcel().quantity(), arrival.parcel().account().lotQuantities(), old.permit().claim().purpose());
                    var physical = resources.bindingsAtAccount(arrival.parcel().account().id());
                    resources = physical.isEmpty() ? resources.reserve(claim, arrival.parcel().account().id())
                            : resources.reserveBound(claim, arrival.parcel().account().id(), physical.getFirst().authorityEpoch());
                    next = new Entry(old.admission(), Phase.IMPORTED, Optional.of(arrival.parcel()), change);
                }
                case ResourceCargoChange.Acknowledge ignored -> {
                    if (old.phase() != Phase.EXPORTED) throw new IllegalArgumentException("cargo acknowledgement precedes source export");
                    next = new Entry(old.admission(), Phase.FINISHED, Optional.empty(), change);
                }
                case ResourceCargoChange.Abandon lost -> {
                    if (old.phase() != Phase.IMPORTED) throw new IllegalArgumentException("cargo loss precedes buyer custody");
                    var account = resources.accounts().get(old.permit().cargoAccount());
                    if (account == null || !account.custody().equals(new ResourceCustody.Actor(lost.death().body().actorId()))
                            || !account.lotQuantities().equals(old.parcel().orElseThrow().account().lotQuantities())) throw new IllegalArgumentException("cargo loss no longer names the actual carrier account");
                    var bindings = resources.bindingsAtAccount(account.id());
                    if (!bindings.isEmpty() && bindings.stream().anyMatch(value -> value.authorityEpoch() != lost.death().body().physicalEpoch()))
                        throw new IllegalArgumentException("cargo loss names another physical incarnation");
                    resources = bindings.isEmpty() ? resources.releaseClaim(account.id(), old.permit().claim().id())
                            : resources.releaseBoundClaim(account.id(), old.permit().claim().id(), bindings.getFirst().authorityEpoch());
                    next = new Entry(old.admission(), Phase.LOST, Optional.empty(), change);
                }
                case ResourceCargoChange.Complete ignored -> {
                    if (old.phase() != Phase.IMPORTED) throw new IllegalArgumentException("cargo receipt precedes import");
                    var account = resources.accounts().get(ContainerResourceAccounts.id((ResourceCustody.Container) old.permit().receiving().custody()));
                    if (account == null || old.parcel().orElseThrow().account().lotQuantities().entrySet().stream()
                            .anyMatch(e -> account.lotQuantities().getOrDefault(e.getKey(), 0) < e.getValue())) throw new IllegalArgumentException("cargo has not reached its retained receiver");
                    var bindings = resources.bindingsAtAccount(account.id());
                    resources = bindings.isEmpty() ? resources.releaseClaim(account.id(), old.permit().claim().id())
                            : resources.releaseBoundClaim(account.id(), old.permit().claim().id(), bindings.getFirst().authorityEpoch());
                    next = new Entry(old.admission(), Phase.FINISHED, Optional.empty(), change);
                }
                case ResourceCargoChange.Cancel ignored -> {
                    if (old.phase() != Phase.RESERVED) throw new IllegalArgumentException("carried or imported cargo must complete or return, not disappear");
                    if (old.admission().role() == ResourceCargoChange.Role.SOURCE) {
                        var permit = old.permit(); var account = resources.accounts().get(permit.sourceAccount());
                        if (account == null || !account.custody().equals(permit.pickup().custody()) || !account.claimQuantities().containsKey(permit.claim().id()))
                            throw new IllegalArgumentException("cargo cancellation follows a real pickup");
                        var bindings = resources.bindingsAtAccount(account.id());
                        resources = bindings.isEmpty() ? resources.releaseClaim(account.id(), permit.claim().id())
                                : resources.releaseBoundClaim(account.id(), permit.claim().id(), bindings.getFirst().authorityEpoch());
                    }
                    next = new Entry(old.admission(), Phase.CANCELLED, Optional.empty(), change);
                }
                default -> throw new IllegalArgumentException("cargo admission is not a continuation");
            }
        }
        return new Applied(new ResourceCargoState(ImmutableLookupMap.withEntry(entries, key, next)), resources);
    }
}
