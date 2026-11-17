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
        FungibleResourceStateCodec.writeClaim(out, value.claim()); ShipmentStateCodec.endpoint(out, value.pickup()); ShipmentStateCodec.endpoint(out, value.receiving());
        out.writeByte(value.splitLots().size());
        for (var entry : new TreeMap<>(value.splitLots()).entrySet()) { CombatWire.id(out, entry.getKey()); CombatWire.id(out, entry.getValue()); }
    }
    public static ResourceCargoPermit permit(DataInputStream in) throws IOException {
        var id = CombatWire.id(in); var source = ResidentAuthorityCodec.owner(in); var destination = ResidentAuthorityCodec.owner(in);
        var grant = ResidentAuthorityCodec.grant(in); var account = CombatWire.id(in); var cargo = CombatWire.id(in); var claim = FungibleResourceStateCodec.readClaim(in);
        var pickup = ShipmentStateCodec.endpoint(in); var receiving = ShipmentStateCodec.endpoint(in); int n = in.readUnsignedByte(); if (n > 64) throw new IOException("cargo split bound");
        var splits = new HashMap<SubjectId, SubjectId>();
        for (int i = 0; i < n; i++) if (splits.putIfAbsent(CombatWire.id(in), CombatWire.id(in)) != null) throw new IOException("duplicate cargo split source");
        return new ResourceCargoPermit(id, source, destination, grant, account, cargo, claim, pickup, receiving, splits);
    }
    private static void parcel(DataOutputStream out, FungibleCargoParcel value) throws IOException {
        CombatWire.id(out, value.delivery()); CombatWire.id(out, value.source()); CombatWire.id(out, value.recipient());
        var bindings = new HashMap<SubjectId, PhysicalStackBinding>(); value.bindings().forEach(binding -> bindings.put(binding.id(), binding));
        FungibleResourceStateCodec.write(out, new FungibleResourceLedger(value.lots(), Map.of(), Map.of(value.account().id(), value.account()), bindings));
    }
    private static FungibleCargoParcel parcel(DataInputStream in) throws IOException {
        var id = CombatWire.id(in); var source = CombatWire.id(in); var recipient = CombatWire.id(in); var contents = FungibleResourceStateCodec.read(in);
        if (contents.accounts().size() != 1 || !contents.claims().isEmpty()) throw new IOException("cargo envelope has competing accounts or claims");
        return new FungibleCargoParcel(id, source, recipient, contents.accounts().values().iterator().next(), contents.lots(), List.copyOf(contents.bindings().values()));
    }
    public static void change(DataOutputStream out, ResourceCargoChange value) throws IOException {
        out.writeByte(value.operation().kind().wireTag()); ResidentAuthorityCodec.owner(out, value.target()); ResidentAuthorityCodec.operation(out, value.operation());
        permit(out, value.permit()); out.writeByte(value.role().tag());
        if (value instanceof ResourceCargoChange.Import arrival) parcel(out, arrival.parcel());
        if (value instanceof ResourceCargoChange.Abandon lost) ResidentAuthorityCodec.death(out, lost.death());
        if (value instanceof ResourceCargoChange.Retarget retarget) ShipmentStateCodec.endpoint(out, retarget.previous());
        if (value instanceof ResourceCargoChange.Rebind rebound) out.writeLong(rebound.previousGeneration());
    }
    public static ResourceCargoChange change(DataInputStream in) throws IOException {
        var tag = OwnerOperationId.Kind.require(in.readUnsignedByte()); var target = ResidentAuthorityCodec.owner(in); var operation = ResidentAuthorityCodec.operation(in);
        var permit = permit(in); var role = ResourceCargoChange.Role.require(in.readUnsignedByte());
        ResourceCargoChange value = switch (tag) {
            case CARGO_ADMIT -> new ResourceCargoChange.Admit(target, operation, permit, role);
            case CARGO_EXPORT -> new ResourceCargoChange.Export(target, operation, permit);
            case CARGO_IMPORT -> new ResourceCargoChange.Import(target, operation, permit, parcel(in));
            case CARGO_ACKNOWLEDGE -> new ResourceCargoChange.Acknowledge(target, operation, permit);
            case CARGO_COMPLETE -> new ResourceCargoChange.Complete(target, operation, permit);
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
        out.writeInt(value.entries().size());
        for (var entry : value.entries().values().stream().sorted(Comparator.comparing(e -> e.permit().carrier().controller().subject())).toList()) {
            change(out, entry.admission()); out.writeByte(entry.phase().tag()); out.writeBoolean(entry.parcel().isPresent());
            if (entry.parcel().isPresent()) parcel(out, entry.parcel().orElseThrow()); change(out, entry.last());
        }
    }
    static ResourceCargoState state(DataInputStream in) throws IOException {
        int n = UnitGroupStateCodec.count(in, SimulationCapacity.MAX_SETTLEMENTS); var values = new HashMap<CanonicalOwnerId, ResourceCargoState.Entry>();
        for (int i = 0; i < n; i++) {
            if (!(change(in) instanceof ResourceCargoChange.Admit admission)) throw new IOException("cargo receipt lacks admission");
            var phase = ResourceCargoState.Phase.require(in.readUnsignedByte()); var parcel = in.readBoolean() ? Optional.of(parcel(in)) : Optional.<FungibleCargoParcel>empty();
            var entry = new ResourceCargoState.Entry(admission, phase, parcel, change(in));
            if (values.putIfAbsent(admission.operation().producer(), entry) != null) throw new IOException("duplicate cargo consumer");
        }
        return new ResourceCargoState(values);
    }
}
