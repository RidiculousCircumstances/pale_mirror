package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Current grammar of neutral cargo permissions and retained handoff receipts. */
public final class ResourceCargoCodec {
    private ResourceCargoCodec() { }
    public static void permit(DataOutputStream out, ResourceCargoPermit value) throws IOException {
        CombatWire.id(out, value.delivery()); ResidentAuthorityCodec.owner(out, value.source()); ResidentAuthorityCodec.owner(out, value.destination());
        ResidentAuthorityCodec.grant(out, value.carrier()); CombatWire.id(out, value.sourceAccount()); CombatWire.id(out, value.cargoAccount());
        FungibleResourceStateCodec.writeClaim(out, value.claim()); ShipmentStateCodec.endpoint(out, value.pickup());
        switch (value.receipt()) {
            case ResourceCargoPermit.Stored stored -> { out.writeByte(1); ShipmentStateCodec.endpoint(out, stored.endpoint()); }
            case ResourceCargoPermit.Carried carried -> { out.writeByte(2); CombatWire.id(out, carried.actor()); ActorItemSlotCodec.write(out, carried.pocket()); }
        }
        out.writeByte(value.splitLots().size());
        for (var entry : new TreeMap<>(value.splitLots()).entrySet()) { CombatWire.id(out, entry.getKey()); CombatWire.id(out, entry.getValue()); }
        out.writeBoolean(value.attachedContainer().isPresent()); if (value.attachedContainer().isPresent()) CombatWire.id(out, value.attachedContainer().orElseThrow());
    }
    public static ResourceCargoPermit permit(DataInputStream in) throws IOException {
        var id = CombatWire.id(in); var source = ResidentAuthorityCodec.owner(in); var destination = ResidentAuthorityCodec.owner(in);
        var grant = ResidentAuthorityCodec.grant(in); var account = CombatWire.id(in); var cargo = CombatWire.id(in); var claim = FungibleResourceStateCodec.readClaim(in);
        var pickup = ShipmentStateCodec.endpoint(in);
        ResourceCargoPermit.Receipt receiving = switch (in.readUnsignedByte()) {
            case 1 -> new ResourceCargoPermit.Stored(ShipmentStateCodec.endpoint(in));
            case 2 -> { var actor = CombatWire.id(in); var slot = ActorItemSlotCodec.read(in);
                if (!(slot instanceof ActorItemSlot.Pocket pocket)) throw new IOException("personal cargo receipt lost its pocket"); yield new ResourceCargoPermit.Carried(actor, pocket); }
            default -> throw new IOException("unknown cargo receipt declaration");
        };
        int n = in.readUnsignedByte(); if (n > 64) throw new IOException("cargo split bound");
        var splits = new HashMap<SubjectId, SubjectId>();
        for (int i = 0; i < n; i++) if (splits.putIfAbsent(CombatWire.id(in), CombatWire.id(in)) != null) throw new IOException("duplicate cargo split source");
        var attached = in.readBoolean() ? Optional.of(CombatWire.id(in)) : Optional.<SubjectId>empty();
        return new ResourceCargoPermit(id, source, destination, grant, account, cargo, claim, pickup, receiving, splits, attached);
    }
    private static void parcel(DataOutputStream out, FungibleCargoParcel value) throws IOException {
        CombatWire.id(out, value.delivery()); CombatWire.id(out, value.source()); CombatWire.id(out, value.recipient());
        var bindings = new HashMap<SubjectId, PhysicalStackBinding>(); value.bindings().forEach(binding -> bindings.put(binding.id(), binding));
        FungibleResourceStateCodec.write(out, new FungibleResourceLedger(value.lots(), Map.of(), Map.of(value.account().id(), value.account()), bindings));
        out.writeBoolean(value.attachedActor().isPresent()); if (value.attachedActor().isPresent()) CombatWire.id(out, value.attachedActor().orElseThrow());
    }
    private static FungibleCargoParcel parcel(DataInputStream in) throws IOException {
        var id = CombatWire.id(in); var source = CombatWire.id(in); var recipient = CombatWire.id(in); var contents = FungibleResourceStateCodec.read(in);
        if (contents.accounts().size() != 1 || !contents.claims().isEmpty()) throw new IOException("cargo envelope has competing accounts or claims");
        var attached = in.readBoolean() ? Optional.of(CombatWire.id(in)) : Optional.<SubjectId>empty();
        return new FungibleCargoParcel(id, source, recipient, contents.accounts().values().iterator().next(), contents.lots(), List.copyOf(contents.bindings().values()), attached);
    }
    public static void change(DataOutputStream out, ResourceCargoChange value) throws IOException {
        out.writeByte(value.operation().kind().wireTag()); ResidentAuthorityCodec.owner(out, value.target()); ResidentAuthorityCodec.operation(out, value.operation());
        permit(out, value.permit()); out.writeByte(value.role().tag());
        if (value instanceof ResourceCargoChange.Admit admission) {
            out.writeInt(admission.retainedReceipts().size());
            for (var key : admission.retainedReceipts().stream().sorted(Comparator.comparing(ResourceCargoState.Key::delivery)).toList()) {
                ResidentAuthorityCodec.owner(out, key.consumer()); CombatWire.id(out, key.delivery());
            }
        }
        if (value instanceof ResourceCargoChange.Import arrival) parcel(out, arrival.parcel());
        if (value instanceof ResourceCargoChange.Abandon lost) ResidentAuthorityCodec.death(out, lost.death());
        if (value instanceof ResourceCargoChange.Retarget retarget) ShipmentStateCodec.endpoint(out, retarget.previous());
        if (value instanceof ResourceCargoChange.Rebind rebound) out.writeLong(rebound.previousGeneration());
    }
    public static ResourceCargoChange change(DataInputStream in) throws IOException {
        var tag = OwnerOperationId.Kind.require(in.readUnsignedByte()); var target = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in);
        var permit = permit(in); var role = ResourceCargoChange.Role.require(in.readUnsignedByte());
        ResourceCargoChange value = switch (tag) {
            case CARGO_ADMIT -> {
                int count = UnitGroupStateCodec.count(in, ResourceCargoState.MAX_PARCELS); var retained = new HashSet<ResourceCargoState.Key>();
                for (int i = 0; i < count; i++) if (!retained.add(new ResourceCargoState.Key(ResidentAuthorityCodec.owner(in), CombatWire.id(in)))) throw new IOException("duplicate retained cargo receipt");
                yield new ResourceCargoChange.Admit(target, operation, permit, role, retained);
            }
            case CARGO_EXPORT -> new ResourceCargoChange.Export(target, operation, permit);
            case CARGO_IMPORT -> new ResourceCargoChange.Import(target, operation, permit, parcel(in));
            case CARGO_ACKNOWLEDGE -> new ResourceCargoChange.Acknowledge(target, operation, permit);
            case CARGO_COMPLETE -> new ResourceCargoChange.Complete(target, operation, permit);
            case CARGO_RECEIVE_CARRIED -> new ResourceCargoChange.ReceiveCarried(target, operation, permit);
            case CARGO_RETIRE -> new ResourceCargoChange.Retire(target, operation, permit, role);
            case CARGO_CANCEL -> new ResourceCargoChange.Cancel(target, operation, permit, role);
            case CARGO_ABANDON -> new ResourceCargoChange.Abandon(target, operation, permit, ResidentAuthorityCodec.death(in));
            case CARGO_RETARGET -> new ResourceCargoChange.Retarget(target, operation, permit, ShipmentStateCodec.endpoint(in));
            case CARGO_REBIND -> new ResourceCargoChange.Rebind(target, operation, permit, role, in.readLong());
            default -> throw new IOException("operation is not a cargo command");
        };
        if (value.role() != role || value.operation().kind() != tag) throw new IOException("cargo role or kind was forged independently");
        return value;
    }
    static void state(DataOutputStream out, ResourceCargoState value) throws IOException {
        out.writeInt(value.admitted().size());
        for (var owner : value.admitted().keySet().stream().sorted(Comparator.comparingInt((CanonicalOwnerId id) -> id.kind().wireTag()).thenComparing(CanonicalOwnerId::subject)).toList()) {
            ResidentAuthorityCodec.owner(out, owner); out.writeLong(value.admitted().get(owner));
        }
        out.writeInt(value.retirements().size());
        for (var receipt : value.retirements().values().stream().sorted(Comparator.comparingInt((ResourceCargoChange.Retire item) -> item.operation().producer().kind().wireTag())
                .thenComparing(item -> item.operation().producer().subject())).toList()) change(out, receipt);
        out.writeInt(value.entries().size());
        for (var entry : value.entries().values().stream().sorted(Comparator.comparingInt((ResourceCargoState.Entry e) -> e.permit().carrier().controller().kind().wireTag())
                .thenComparing(e -> e.permit().carrier().controller().subject()).thenComparing(e -> e.permit().delivery())).toList()) {
            change(out, entry.admission()); out.writeByte(entry.phase().tag()); out.writeBoolean(entry.parcel().isPresent());
            if (entry.parcel().isPresent()) parcel(out, entry.parcel().orElseThrow()); change(out, entry.last());
        }
    }
    static ResourceCargoState state(DataInputStream in) throws IOException {
        int consumers = UnitGroupStateCodec.count(in, ResourceCargoState.MAX_CONSUMERS); var admitted = new HashMap<CanonicalOwnerId, Long>();
        for (int i = 0; i < consumers; i++) if (admitted.putIfAbsent(ResidentAuthorityCodec.owner(in), in.readLong()) != null) throw new IOException("duplicate cargo admission watermark");
        int acknowledgements = UnitGroupStateCodec.count(in, ResourceCargoState.MAX_CONSUMERS); var retirements = new HashMap<CanonicalOwnerId, ResourceCargoChange.Retire>();
        for (int i = 0; i < acknowledgements; i++) if (!(change(in) instanceof ResourceCargoChange.Retire receipt)
                || retirements.putIfAbsent(receipt.operation().producer(), receipt) != null) throw new IOException("invalid cargo retirement acknowledgement");
        int n = UnitGroupStateCodec.count(in, ResourceCargoState.MAX_ENTRIES); var values = new HashMap<ResourceCargoState.Key, ResourceCargoState.Entry>();
        for (int i = 0; i < n; i++) {
            if (!(change(in) instanceof ResourceCargoChange.Admit admission)) throw new IOException("cargo receipt lacks admission");
            var phase = ResourceCargoState.Phase.require(in.readUnsignedByte()); var parcel = in.readBoolean() ? Optional.of(parcel(in)) : Optional.<FungibleCargoParcel>empty();
            var entry = new ResourceCargoState.Entry(admission, phase, parcel, change(in));
            if (values.putIfAbsent(ResourceCargoState.Key.of(admission.permit()), entry) != null) throw new IOException("duplicate cargo delivery");
        }
        return new ResourceCargoState(values, admitted, retirements);
    }
}
