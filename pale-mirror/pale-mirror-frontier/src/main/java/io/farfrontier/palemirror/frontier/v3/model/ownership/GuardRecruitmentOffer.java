package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.ExactItemStack;
import io.farfrontier.palemirror.frontier.v3.model.ShipmentEndpoint;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import java.util.Objects;

/** Economy's retained employment offer. It authorizes consideration, not a body, reservation or native pickup. */
public record GuardRecruitmentOffer(CanonicalOwnerId target, OwnerOperationId operation, SubjectId duty,
        CanonicalOwnerId residentAuthority, long expectedGeneration, CanonicalOwnerId equipmentOwner, ExactItemStack item,
        long equipmentRevision, ShipmentEndpoint source, CombatMethod method, int desiredStaffing) {
    public GuardRecruitmentOffer {
        Objects.requireNonNull(target); Objects.requireNonNull(operation); Objects.requireNonNull(duty); Objects.requireNonNull(residentAuthority);
        Objects.requireNonNull(equipmentOwner); Objects.requireNonNull(item); Objects.requireNonNull(source); Objects.requireNonNull(method);
        if (target.kind() != CanonicalOwnerId.Kind.SETTLEMENT_SECURITY || operation.kind() != OwnerOperationId.Kind.GUARD_RECRUITMENT_OFFER
                || !operation.producer().equals(new CanonicalOwnerId(target.world(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, target.subject()))
                || residentAuthority.kind() != CanonicalOwnerId.Kind.ACTOR_EXECUTION || !residentAuthority.world().equals(target.world())
                || equipmentOwner.kind() != CanonicalOwnerId.Kind.EXACT_CUSTODY || !equipmentOwner.world().equals(target.world())
                || !equipmentOwner.subject().equals(item.id()) || !item.economicOwnerId().equals(target.subject())
                || !source.settlementId().equals(target.subject()) || expectedGeneration < 0 || equipmentRevision < 0 || desiredStaffing < 1)
            throw new IllegalArgumentException("guard offer lacks its exact economic sponsor, home, resident or equipment source");
    }
}
