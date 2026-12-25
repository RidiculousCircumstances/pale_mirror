package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.util.*;

/** Finite fresh-world input shared by persistent owners and native source creation. */
public record InitialResourceDeclarations(List<ExactEquipmentGenesis> equipment, List<ResourceStockGenesis> stock) {
    public InitialResourceDeclarations { equipment = List.copyOf(equipment); stock = List.copyOf(stock); }
    public static InitialResourceDeclarations from(FrontierBootstrap bootstrap, ExactInventory inventory) {
        var homes = bootstrap.settlements().stream().map(Settlement::id).collect(java.util.stream.Collectors.toSet());
        var sources = new TreeMap<SubjectId, ResourceStockGenesis.Source>();
        inventory.containers().values().stream().filter(container -> homes.contains(container.ownerId()) && (container.storage().isPresent() || container.productionStation().isPresent()))
                .sorted(Comparator.comparing(ContainerRecord::id)).forEach(container -> {
                    var surface = inventory.surfaces().get(container.id());
                    if (surface == null || !surface.fixed()) throw new IllegalArgumentException("initial stock requires a fixed declared source");
                    sources.put(container.id(), new ResourceStockGenesis.Source(container,
                            new ContainerSurface(container.id(), surface.location(), ContainerSurfaceStatus.ACTIVE),
                            new PhysicalCustodyLease(ReferenceContainerCustody.scopeId(container.id()), container.id(), ReferenceContainerCustody.PROVIDER_ID,
                                    1, 0, 0, PhysicalCustodyLeaseStatus.ACQUIRED, null)));
                });
        var equipment = inventory.items().values().stream().sorted(Comparator.comparing(ExactItemStack::id)).map(item -> {
            if (!(item.custody() instanceof InventoryCustody.ContainerSlot slot)) throw new IllegalArgumentException("fresh equipment is not stored");
            var source = Objects.requireNonNull(sources.get(slot.containerId()), "initial equipment source is undeclared");
            return new ExactEquipmentGenesis(item, source.container(), source.surface(), source.custody());
        }).toList();
        var original = inventory.fungibleResources();
        var stock = new ArrayList<ResourceStockGenesis>();
        for (var home : bootstrap.settlements()) {
            var local = sources.values().stream().filter(source -> source.container().ownerId().equals(home.id())).toList();
            if (local.isEmpty()) continue;
            var people = OwnedActorDeclaration.of(bootstrap).values().stream()
                    .filter(actor -> actor.settlementId().equals(home.id()) && actor.initialLocation().kind() == ActorKind.RESIDENT)
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(OwnedActorDeclaration::id, java.util.function.Function.identity()));
            var accounts = new TreeMap<SubjectId, CustodyAccount>(); var lots = new TreeMap<SubjectId, ResourceLot>();
            for (var account : original.accounts().values()) {
                boolean localAccount = account.custody() instanceof ResourceCustody.Actor actor ? people.containsKey(actor.actorId())
                        : account.custody() instanceof ResourceCustody.Container container && sources.containsKey(container.containerId())
                            && sources.get(container.containerId()).container().ownerId().equals(home.id());
                if (!localAccount) continue;
                accounts.put(account.id(), account);
                account.lotQuantities().keySet().forEach(id -> lots.put(id, original.lots().get(id)));
            }
            var mobile = OwnedActorDeclaration.of(bootstrap).values().stream().flatMap(actor -> actor.attachedStorage().stream())
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::actorId, java.util.function.Function.identity()));
            stock.add(new ResourceStockGenesis(home.id(), new FungibleResourceLedger(lots, Map.of(), accounts, Map.of()), local, mobile, people));
        }
        return new InitialResourceDeclarations(equipment, stock);
    }

    public String registrationDigest(FrontierBootstrap bootstrap) {
        if (equipment.isEmpty() && stock.isEmpty()) return bootstrap.canonicalSha256();
        try {
            var hash = java.security.MessageDigest.getInstance("SHA-256");
            hash.update(bootstrap.canonicalSha256().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            hash.update(io.farfrontier.palemirror.frontier.v3.persistence.ExactEquipmentGenesisCodec.encode(equipment));
            hash.update(io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockGenesisCodec.encode(stock));
            return HexFormat.of().formatHex(hash.digest());
        } catch (java.security.NoSuchAlgorithmException missing) { throw new IllegalStateException("SHA-256 unavailable", missing); }
    }
}
