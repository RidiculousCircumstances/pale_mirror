package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** An ordinary menu move planned by Minecraft before the real callback. The
 * resource owner previews and later applies the same existing quantity laws. */
public record PlayerStockContainerMove(ResourceStockLayout.Container source,
        Optional<CustodyAccount> before, List<PhysicalStackBinding> bindings,
        List<FungiblePhysicalObservation.Stack> after, UUID player, UUID interaction,
        long sourceIncarnation, long playerIncarnation, int menuId, long menuIncarnation,
        int slot, int button, String playerBefore, String playerAfter) implements ResourceStockNativeEffect {
    public PlayerStockContainerMove {
        Objects.requireNonNull(source); Objects.requireNonNull(before); Objects.requireNonNull(player); Objects.requireNonNull(interaction);
        bindings = List.copyOf(bindings); after = List.copyOf(after);
        if (bindings.size() > 27 || after.size() > 27 || sourceIncarnation < 1 || playerIncarnation < 1
                || menuId < 1 || menuIncarnation < 1 || slot < 0 || slot >= 63 || button < 0 || button > 1
                || !playerBefore.matches("[a-f0-9]{64}") || !playerAfter.matches("[a-f0-9]{64}")
                || playerBefore.equals(playerAfter)
                || before.filter(account -> !account.id().equals(ContainerResourceAccounts.id(source.custody()))
                    || !account.custody().equals(source.custody())).isPresent()
                || before.isEmpty() && !bindings.isEmpty()
                || bindings.stream().anyMatch(binding -> !binding.accountId().equals(ContainerResourceAccounts.id(source.custody()))
                    || binding.authorityEpoch() != source.epoch())
                || after.stream().anyMatch(stack -> !(stack.address() instanceof PhysicalStackAddress.ContainerSlot address)
                    || !address.slot().containerId().equals(source.custody().containerId()) || address.slot().slot()>=27)
                || after.stream().map(FungiblePhysicalObservation.Stack::address).distinct().count()!=after.size())
            throw new IllegalArgumentException("player quantity move lost its declared current menu/source footprint");
    }
    @Override public SubjectId sourceAccount() { return ContainerResourceAccounts.id(source.custody()); }
    @Override public Set<SubjectId> accounts() { return Set.of(sourceAccount()); }
    @Override public Set<SubjectId> containers() { return Set.of(source.custody().containerId()); }
    @Override public Optional<SubjectId> actor() { return Optional.empty(); }
    @Override public void requireScope(CanonicalOwnerId owner) {
        if (!source.stock().equals(owner)) throw new IllegalArgumentException("player quantity move belongs to another stock owner");
    }
    @Override public void requirePreimage(CanonicalOwnerId owner, FungibleResourceLedger ledger) {
        requireScope(owner);
        if (!before.equals(Optional.ofNullable(ledger.accounts().get(sourceAccount())))
                || !new HashSet<>(bindings).equals(new HashSet<>(ledger.bindingsAtAccount(sourceAccount()))))
            throw new IllegalArgumentException("player quantity move has a stale account or slot layout");
    }
    @Override public FungibleResourceLedger apply(CanonicalOwnerId owner, FungibleResourceLedger ledger) {
        requirePreimage(owner, ledger);
        // Claimed quantities cannot be withdrawn by a player without a separate
        // owner-issued release. The ordinary unclaimed gift/exit laws are reused.
        var change = FungibleContainerPlayerEdit.classify(ledger, sourceAccount(), source.custody(), owner.subject(),
                source.epoch(), player, interaction, after, Set.of());
        return switch (change) {
            case FungibleStockContributionObserved gift -> ledger.contributeObserved(gift.accountId(), source.custody(),
                    gift.authorityEpoch(), gift.contribution(), gift.observed());
            case FungibleStockDepartureObserved exit -> ledger.departObserved(exit.sourceAccountId(), exit.authorityEpoch(), exit.departedLots(), exit.remaining());
            case FungibleStackLayoutObserved layout -> ledger.rebind(layout.accountId(), layout.authorityEpoch(), FungiblePhysicalObservation.bind(ledger, layout.accountId(), layout.authorityEpoch(), layout.stacks()));
            default -> throw new IllegalArgumentException("unsupported player quantity consequence");
        };
    }
}
