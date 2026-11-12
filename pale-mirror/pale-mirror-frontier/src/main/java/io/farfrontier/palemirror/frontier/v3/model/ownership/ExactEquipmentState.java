package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.InventoryCustody;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** One exact equipment owner. A family keeps a reference to this claim, not its own authoritative reservation copy. */
public record ExactEquipmentState(CanonicalOwnerId owner, ExactItemStack item, long revision,
        Map<CanonicalOwnerId, Set<ActorActivityKind>> permittedUses, Map<CanonicalOwnerId, Long> acceptedSequences,
        Optional<ExactEquipmentChange.Reserve> reservation, Optional<ExactEquipmentChange> lastAccepted) {
    public static final int MAX_CONTROLLERS = 8;
    public ExactEquipmentState {
        Objects.requireNonNull(owner); Objects.requireNonNull(item); Objects.requireNonNull(reservation); Objects.requireNonNull(lastAccepted);
        permittedUses = permittedUses.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
        acceptedSequences = Map.copyOf(acceptedSequences);
        if (owner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !owner.subject().equals(item.id()) || revision < 0
                || permittedUses.isEmpty() || permittedUses.size() > MAX_CONTROLLERS || !permittedUses.keySet().equals(acceptedSequences.keySet())
                || permittedUses.values().stream().anyMatch(Set::isEmpty) || revision == 0 && (reservation.isPresent() || lastAccepted.isPresent()))
            throw new IllegalArgumentException("equipment state lacks its exact item, bounded controllers or initial revision");
        for (var controller : acceptedSequences.entrySet()) {
            if (!controller.getKey().world().equals(owner.world()) || !controller.getKey().subject().equals(item.economicOwnerId())
                    || controller.getKey().kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY
                        && controller.getKey().kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY
                    || controller.getValue() < 0)
                throw new IllegalArgumentException("equipment use requires its declared economic owner's controller");
        }
        var uses = permittedUses; var sequences = acceptedSequences;
        reservation.ifPresent(claim -> {
            if (!claim.target().equals(owner) || claim.expectedRevision() >= revision
                    || sequences.getOrDefault(claim.operation().producer(), -1L) < claim.operation().sequence()
                    || !uses.getOrDefault(claim.operation().producer(), Set.of()).contains(claim.activity().activity().kind()))
                throw new IllegalArgumentException("equipment claim lost its exact accepted use");
        });
        lastAccepted.ifPresent(change -> {
            if (!change.target().equals(owner) || sequences.getOrDefault(change.operation().producer(), -1L) < change.operation().sequence())
                throw new IllegalArgumentException("equipment receipt lost its exact controller");
        });
    }
    public static ExactEquipmentState fresh(CanonicalOwnerId owner, ExactItemStack item,
            Map<CanonicalOwnerId, Set<ActorActivityKind>> permittedUses) {
        var sequences = new java.util.LinkedHashMap<CanonicalOwnerId, Long>(); permittedUses.keySet().forEach(controller -> sequences.put(controller, 0L));
        return new ExactEquipmentState(owner, item, 0, permittedUses, sequences, Optional.empty(), Optional.empty());
    }
    public ExactEquipmentState apply(ExactEquipmentChange change) {
        if (lastAccepted.equals(Optional.of(change))) return this;
        if (!change.target().equals(owner) || !acceptedSequences.containsKey(change.operation().producer())
                || change.operation().sequence() <= acceptedSequences.get(change.operation().producer()) || revision == Long.MAX_VALUE)
            throw new IllegalArgumentException("foreign, repeated or exhausted equipment operation");
        Optional<ExactEquipmentChange.Reserve> next;
        if (change instanceof ExactEquipmentChange.Reserve reserve) {
            if (reservation.isPresent() || reserve.expectedRevision() != revision || !reserve.expectedItem().equals(item)
                    || !permittedUses.get(reserve.operation().producer()).contains(reserve.activity().activity().kind())
                    || !(item.custody() instanceof InventoryCustody.ContainerSlot slot)
                    || !slot.containerId().equals(reserve.source().containerId()))
                throw new IllegalArgumentException("equipment use has a stale, claimed or foreign exact source");
            next = Optional.of(reserve);
        } else {
            var release = (ExactEquipmentChange.Release) change;
            if (reservation.filter(claim -> claim.operation().equals(release.reservation())).isEmpty())
                throw new IllegalArgumentException("release does not name the current exact equipment claim");
            next = Optional.empty();
        }
        var sequences = new java.util.LinkedHashMap<>(acceptedSequences); sequences.put(change.operation().producer(), change.operation().sequence());
        return new ExactEquipmentState(owner, item, Math.incrementExact(revision), permittedUses, sequences, next, Optional.of(change));
    }
}
