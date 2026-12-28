package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.execution.ActorActivityKind;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.io.*;
import java.util.*;

/** Current-schema resource events reuse the quantity, personal-supply and physical-observation grammars. */
public final class ResourceStockCodec {
    private static final int FORMAT=37,/** Before station use was recorded; everything else is unchanged. */ WITHOUT_USE=36,MAX_BYTES=64*1024*1024;
    private ResourceStockCodec() { }
    /** A group owns two explicitly tagged transfer purposes: unclaimed
     * provisions and reserved merchandise. The stock/claim scope still admits
     * the decoded request; its wire tag grants no additional authority. */
    static void order(DataOutputStream out, ResourceStockChange.Borrow access, ActorResourceItemOrder value) throws IOException {
        boolean claimed = access.activity().execution().activityKind() == ActorActivityKind.TRADE_TRANSPORT;
        if (access.activity().execution().activityKind() == ActorActivityKind.GROUP_MEMBER) {
            claimed = ((ActorContainerItemOrder.Portion.Fungible) value.portion()).claimId().isPresent(); out.writeByte(claimed ? 2 : 1);
        }
        if (claimed) ResourceItemOrderCodec.writeClaimed(out, value); else ResourceItemOrderCodec.write(out, value);
    }
    static ActorResourceItemOrder order(DataInputStream in, ResourceStockChange.Borrow access) throws IOException {
        boolean claimed = access.activity().execution().activityKind() == ActorActivityKind.TRADE_TRANSPORT;
        if (access.activity().execution().activityKind() == ActorActivityKind.GROUP_MEMBER) claimed = switch (in.readUnsignedByte()) {
            case 1 -> false; case 2 -> true; default -> throw new IOException("unknown group transfer purpose");
        };
        return claimed ? ResourceItemOrderCodec.readClaimed(in) : ResourceItemOrderCodec.read(in);
    }
    public static byte[] event(ResourceStockChange event) { return write(out->{out.writeByte(FORMAT);change(out,event);}); }
    public static ResourceStockChange event(byte[] bytes) { return read(bytes,in->{format(in);return change(in,0);}); }
    public static byte[] nativeEffect(ResourceStockNativeEffect effect) {
        return write(out->{out.writeByte(FORMAT);ResourceStockNativeCodec.effect(out,effect);});
    }
    static void borrow(DataOutputStream out,ResourceStockChange.Borrow value)throws IOException {
        ResidentAuthorityCodec.owner(out,value.target());ResidentAuthorityCodec.operation(out,value.operation());
        ResidentAuthorityCodec.owner(out,value.client());ResidentAuthorityCodec.grant(out,value.activity());
        out.writeBoolean(value.economicUse().isPresent()); if (value.economicUse().isPresent()) SettlementProductionPlanCodec.use(out, value.economicUse().orElseThrow());
        out.writeBoolean(value.consumption().isPresent()); if (value.consumption().isPresent()) SettlementProductionPlanCodec.consumptionSlice(out, value.consumption().orElseThrow());
        OwnerIntentCodec.obligation(out, value.obligation());
    }
    static ResourceStockChange.Borrow borrow(DataInputStream in)throws IOException {
        return new ResourceStockChange.Borrow(ResidentAuthorityCodec.owner(in),ResidentAuthorityCodec.operation(in),ResidentAuthorityCodec.owner(in),ResidentAuthorityCodec.grant(in),
                in.readBoolean() ? Optional.of(SettlementProductionPlanCodec.use(in)) : Optional.empty(),
                in.readBoolean() ? Optional.of(SettlementProductionPlanCodec.consumptionSlice(in)) : Optional.empty(), OwnerIntentCodec.obligation(in));
    }
    static void change(DataOutputStream out,ResourceStockChange value)throws IOException {
        switch(value) {
            case ResourceAllocationChanged request -> { out.writeByte(17); ResidentAuthorityCodec.owner(out, request.target()); ResidentAuthorityCodec.operation(out, request.operation()); SettlementProductionPlanCodec.plan(out, request.plan()); }
            case ResourceStockOperatorWithdrawal request -> {
                out.writeByte(16); ResidentAuthorityCodec.owner(out,request.target()); ResidentAuthorityCodec.operation(out,request.operation());
                out.writeLong(request.expectedRevision()); ResourceStockSourceCodec.source(out,request.source());
                FungibleResourceStateCodec.writeAccount(out,request.expected()); ShipmentStateCodec.lots(out,request.lots());
            }
            case ResourceStockSourceTransfer request -> {out.writeByte(15);ResourceStockSourceTransferCodec.write(out,request);}
            case ResourceStockChange.Borrow request -> {out.writeByte(1);borrow(out,request);}
            case ResourceStockChange.Release request -> {
                out.writeByte(2);ResidentAuthorityCodec.owner(out,request.target());ResidentAuthorityCodec.operation(out,request.operation());borrow(out,request.access());
            }
            case ResourceStockChange.Transfer request -> {
                out.writeByte(3);ResidentAuthorityCodec.owner(out,request.target());ResidentAuthorityCodec.operation(out,request.operation());borrow(out,request.access());
                CombatWire.actuation(out,request.actuation());
                order(out, request.access(), request.order()); ActorItemTransferStepCodec.write(out, request.step());
                out.writeBoolean(request.mobile().isPresent()); if (request.mobile().isPresent()) ResourceStockMobileCodec.write(out, request.mobile().orElseThrow());
            }
            case ResourceStockChange.Consume request -> {
                out.writeByte(4);ResidentAuthorityCodec.owner(out,request.target());ResidentAuthorityCodec.operation(out,request.operation());borrow(out,request.access());
                CombatWire.actuation(out,request.actuation());PhysicalStackBindingCodec.write(out,request.binding());ShipmentStateCodec.lots(out,request.lots());
            }
            case ResourceStockChange.Observed observed -> {
                out.writeByte(5);change(out,observed.request());ResidentAuthorityCodec.operation(out,observed.operation());
                out.writeByte(switch(observed.outcome()){case APPLIED->1;case UNUSED->2;case AMBIGUOUS->3;});
                PhysicalObservationStackCodec.writeStacks(out,observed.source());PhysicalObservationStackCodec.writeStacks(out,observed.destination());
                CombatWire.uuid(out,observed.nativeTicket());out.writeUTF(observed.nativeFingerprint());
            }
            case ResourceStockChange.Closed closed -> {out.writeByte(6);change(out,closed.observed());ResidentAuthorityCodec.operation(out,closed.operation());}
            case ResourceStockChange.LayoutObserved observed -> {
                out.writeByte(7);ResidentAuthorityCodec.owner(out,observed.target());ResidentAuthorityCodec.operation(out,observed.operation());layout(out,observed.layout());
            }
            case ResourceStockChange.Unattempted unused -> { out.writeByte(9); change(out, unused.request()); ResidentAuthorityCodec.owner(out, unused.publisher()); }
            case ResourceCargoChange cargo -> { out.writeByte(14); ResourceCargoCodec.change(out, cargo); }
            case ResourceExtractionAccrued accrued -> { out.writeByte(13); ResourceExtractionCodec.write(out, accrued); }
            case StationStockCold station -> { out.writeByte(12); StationStockCodec.cold(out, station); }
            case ResourceStockColdChange coldChange -> { out.writeByte(11); ResourceStockColdCodec.change(out, coldChange); }
            case ResourceStockSourceChange sourceChange -> { out.writeByte(10); ResourceStockSourceCodec.change(out, sourceChange); }
            case ResourceStockNativeChange nativeChange -> {out.writeByte(8);ResourceStockNativeCodec.change(out,nativeChange);}
        }
    }
    static ResourceStockChange change(DataInputStream in,int depth)throws IOException {
        if(depth>2)throw new IOException("resource event nesting bound");
        return switch(in.readUnsignedByte()) {
            case 16 -> new ResourceStockOperatorWithdrawal(ResidentAuthorityCodec.owner(in),ResidentAuthorityCodec.operation(in),in.readLong(),ResourceStockSourceCodec.source(in),FungibleResourceStateCodec.readAccount(in),
                ShipmentStateCodec.lots(in));
            case 15 -> ResourceStockSourceTransferCodec.read(in);
            case 9 -> {
                if (!(change(in, depth + 1) instanceof ResourceStockChange.Prepared request)) throw new IOException("unused interaction lost its preparation");
                yield new ResourceStockChange.Unattempted(request, ResidentAuthorityCodec.owner(in));
            }
            case 1 -> borrow(in);
            case 2 -> new ResourceStockChange.Release(ResidentAuthorityCodec.owner(in),ResidentAuthorityCodec.operation(in),borrow(in));
            case 3 -> {
                var owner=ResidentAuthorityCodec.owner(in);var operation=ResidentAuthorityCodec.operation(in);var access=borrow(in);var actuation=CombatWire.actuation(in);
                var order = order(in, access); var step = ActorItemTransferStepCodec.read(in);
                yield new ResourceStockChange.Transfer(owner, operation, access, actuation, order, step, in.readBoolean() ? Optional.of(ResourceStockMobileCodec.read(in)) : Optional.empty());
            }
            case 4 -> new ResourceStockChange.Consume(ResidentAuthorityCodec.owner(in),ResidentAuthorityCodec.operation(in),borrow(in),CombatWire.actuation(in),PhysicalStackBindingCodec.read(in),ShipmentStateCodec.lots(in));
            case 5 -> {
                if(!(change(in,depth+1) instanceof ResourceStockChange.Prepared request))throw new IOException("resource outcome lacks its exact prepared request");
                var operation=ResidentAuthorityCodec.operation(in);var outcome=switch(in.readUnsignedByte()) {
                    case 1->ResourceStockChange.Outcome.APPLIED;case 2->ResourceStockChange.Outcome.UNUSED;case 3->ResourceStockChange.Outcome.AMBIGUOUS;default->throw new IOException("unknown resource outcome");
                };
                yield new ResourceStockChange.Observed(request,operation,outcome,PhysicalObservationStackCodec.readStacks(in),PhysicalObservationStackCodec.readStacks(in),CombatWire.uuid(in),in.readUTF());
            }
            case 6 -> {
                if(!(change(in,depth+1) instanceof ResourceStockChange.Observed observed))throw new IOException("resource closure lacks its exact observed request");
                yield new ResourceStockChange.Closed(observed,ResidentAuthorityCodec.operation(in));
            }
            case 7 -> new ResourceStockChange.LayoutObserved(ResidentAuthorityCodec.owner(in),ResidentAuthorityCodec.operation(in),layout(in));
            case 8 -> ResourceStockNativeCodec.change(in,0);
            case 10 -> ResourceStockSourceCodec.change(in);
            case 11 -> ResourceStockColdCodec.change(in);
            case 12 -> StationStockCodec.cold(in);
            case 13 -> ResourceExtractionCodec.read(in);
            case 14 -> ResourceCargoCodec.change(in);
            case 17 -> new ResourceAllocationChanged(ResidentAuthorityCodec.owner(in), ResidentAuthorityCodec.operation(in), SettlementProductionPlanCodec.plan(in));
            default -> throw new IOException("unknown resource event tag");
        };
    }
    static void layout(DataOutputStream out,ResourceStockLayout layout)throws IOException {
        FungibleResourceStateCodec.writeAccount(out,layout.expected());out.writeByte(layout.bindingsBefore().size());
        for(var binding:layout.bindingsBefore())PhysicalStackBindingCodec.write(out,binding);
        switch(layout.source()) {
            case ResourceStockLayout.Actor actor -> {
                out.writeByte(1);CombatWire.body(out,actor.body());var proof=ActorBodyOwnerCodec.snapshot(actor.authority());out.writeInt(proof.length);out.write(proof);
            }
            case ResourceStockLayout.Container container -> {
                out.writeByte(2);ResidentAuthorityCodec.owner(out,container.stock());FungibleResourceStateCodec.writeResourceCustody(out,container.custody());
                PhysicalReplicaCustodyPayloadCodecs.writeLease(out,container.authority());
            }
            case ResourceStockLayout.Attached attached -> {
                out.writeByte(3); CombatWire.body(out, attached.carrier().body());
                var proof = ActorBodyOwnerCodec.snapshot(attached.carrier().authority()); out.writeInt(proof.length); out.write(proof);
                FungibleResourceStateCodec.writeResourceCustody(out, attached.custody()); out.writeByte(attached.slots());
            }
        }
        PhysicalObservationStackCodec.writeStacks(out,layout.observed());
    }
    static ResourceStockLayout layout(DataInputStream in)throws IOException {
        var expected=FungibleResourceStateCodec.readAccount(in);int count=in.readUnsignedByte();if(count>27)throw new IOException("resource layout preimage bound");
        var before=new ArrayList<PhysicalStackBinding>();for(int i=0;i<count;i++)before.add(PhysicalStackBindingCodec.read(in));
        ResourceStockLayout.Source source=switch(in.readUnsignedByte()) {
            case 1 -> {
                var body=CombatWire.body(in);int length=in.readInt();if(length<1 || length>MAX_BYTES || length>in.available())throw new IOException("resource body proof bound");
                yield new ResourceStockLayout.Actor(body,ActorBodyOwnerCodec.snapshot(in.readNBytes(length)));
            }
            case 2 -> {
                var owner=ResidentAuthorityCodec.owner(in);var custody=FungibleResourceStateCodec.readResourceCustody(in);
                if(!(custody instanceof ResourceCustody.Container container))throw new IOException("resource layout lost its declared container custody");
                yield new ResourceStockLayout.Container(owner,container,PhysicalReplicaCustodyPayloadCodecs.readLease(in));
            }
            case 3 -> {
                var body = CombatWire.body(in); int length = in.readInt();
                if (length < 1 || length > MAX_BYTES || length > in.available()) throw new IOException("attached body proof bound");
                var authority = ActorBodyOwnerCodec.snapshot(in.readNBytes(length)); var custody = FungibleResourceStateCodec.readResourceCustody(in);
                if (!(custody instanceof ResourceCustody.Container container)) throw new IOException("attached layout lost container custody");
                yield new ResourceStockLayout.Attached(new ResourceStockLayout.Actor(body, authority), container, in.readUnsignedByte());
            }
            default -> throw new IOException("unknown resource layout source");
        };
        return new ResourceStockLayout(expected,before,source,PhysicalObservationStackCodec.readStacks(in));
    }
    private static final Comparator<CanonicalOwnerId> OWNERS=Comparator.comparing((CanonicalOwnerId value)->value.world().value())
            .thenComparingInt(value->value.kind().wireTag()).thenComparing(value->value.subject().value());
    public static byte[] snapshot(ResourceStockState state) {
        return write(out->{
            out.writeByte(FORMAT);ResidentAuthorityCodec.owner(out,state.owner());out.writeLong(state.revision());FungibleResourceStateCodec.write(out,state.resources());ResourceStockSourceCodec.sources(out,state.sources());
            TransportFleetStateCodec.write(out, new io.farfrontier.palemirror.frontier.v3.model.expedition.TransportFleet(state.mobile().values().stream()
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::actorId, java.util.function.Function.identity()))));
            out.writeByte(state.controllers().size());
            for(var controller:state.controllers().keySet().stream().sorted(OWNERS).toList()) {
                ResidentAuthorityCodec.owner(out,controller);var uses=state.controllers().get(controller);out.writeByte(uses.size());
                for(var use:uses.stream().sorted(Comparator.comparingInt(FrontierWireTags::tag)).toList())out.writeByte(FrontierWireTags.tag(use));
            }
            out.writeInt(state.access().size());for(var client:state.access().keySet().stream().sorted(OWNERS).toList())borrow(out,state.access().get(client));
            out.writeInt(state.accessSequences().size());for(var client:state.accessSequences().keySet().stream().sorted(OWNERS).toList()) {
                ResidentAuthorityCodec.owner(out,client);out.writeLong(state.accessSequences().get(client));
            }
            out.writeInt(state.operationSequences().size());
            for(var key:state.operationSequences().keySet().stream().sorted(Comparator.comparing(ResourceStockState.Requester::client,OWNERS).thenComparingInt(value->value.kind().wireTag())).toList()) {
                ResidentAuthorityCodec.owner(out,key.client());out.writeByte(key.kind().wireTag());out.writeLong(state.operationSequences().get(key));
            }
            out.writeInt(state.pending().size());for(var client:state.pending().keySet().stream().sorted(OWNERS).toList()) {
                var pending=state.pending().get(client);change(out,pending.request());out.writeBoolean(pending.observed().isPresent());
                if(pending.observed().isPresent())change(out,pending.observed().orElseThrow());
            }
            out.writeInt(state.closed().size());for(var client:state.closed().keySet().stream().sorted(OWNERS).toList())change(out,state.closed().get(client));
            out.writeInt(state.unattempted().size()); for (var client : state.unattempted().keySet().stream().sorted(OWNERS).toList()) change(out, state.unattempted().get(client));
            out.writeInt(state.cold().size());
            for (var client : state.cold().keySet().stream().sorted(OWNERS).toList()) ResourceStockColdCodec.change(out, state.cold().get(client));
            out.writeInt(state.stationUses().size());
            for (var key : state.stationUses().keySet().stream().sorted(OWNERS).toList()) StationStockCodec.cold(out, state.stationUses().get(key));
            out.writeInt(state.extractions().size());
            for (var client : state.extractions().keySet().stream().sorted(OWNERS).toList()) ResourceExtractionCodec.write(out, state.extractions().get(client));
            ResourceCargoCodec.state(out, state.cargo());
            out.writeLong(state.nativeEffects().admitted());out.writeInt(state.nativeEffects().pending().size());
            for(var key:state.nativeEffects().pending().keySet().stream().sorted().toList()) {
                var value=state.nativeEffects().pending().get(key);ResourceStockNativeCodec.change(out,value.request());out.writeBoolean(value.observed().isPresent());
                if(value.observed().isPresent())ResourceStockNativeCodec.change(out,value.observed().orElseThrow());
            }
            out.writeInt(state.nativeEffects().closed().size());
            for(var key:state.nativeEffects().closed().keySet().stream().sorted().toList())ResourceStockNativeCodec.change(out,state.nativeEffects().closed().get(key));
            SettlementProductionPlanCodec.assignments(out, state.allocations());
        });
    }
    public static ResourceStockState snapshot(byte[] bytes) {
        return read(bytes,in->{
            int schema=format(in);var owner=ResidentAuthorityCodec.owner(in);long revision=in.readLong();var resources=FungibleResourceStateCodec.read(in);var sources=ResourceStockSourceCodec.sources(in);
            var mobile = TransportFleetStateCodec.read(in).assets().values().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::containerId, java.util.function.Function.identity()));
            var controllers=new LinkedHashMap<CanonicalOwnerId,Set<ActorActivityKind>>();
            int controllerCount=in.readUnsignedByte();if(controllerCount<1 || controllerCount>8)throw new IOException("resource controller bound");
            for(int i=0;i<controllerCount;i++) {
                var controller=ResidentAuthorityCodec.owner(in);int count=in.readUnsignedByte();
                if(count<1 || count>ActorActivityKind.values().length)throw new IOException("resource controller use bound");
                var uses=EnumSet.noneOf(ActorActivityKind.class);
                for(int j=0;j<count;j++)if(!uses.add(FrontierWireTags.require(ActorActivityKind.class,in.readUnsignedByte())))throw new IOException("duplicate resource controller use");
                unique(controllers,controller,uses);
            }
            var access=new LinkedHashMap<CanonicalOwnerId,ResourceStockChange.Borrow>();
            for(int i=0,n=count(in,SimulationCapacity.MAX_RESIDENTS);i<n;i++){var value=borrow(in);unique(access,value.client(),value);}
            var accessSequences=new LinkedHashMap<CanonicalOwnerId,Long>();
            for(int i=0,n=count(in,SimulationCapacity.MAX_RESIDENTS);i<n;i++)unique(accessSequences,ResidentAuthorityCodec.owner(in),in.readLong());
            var sequences=new LinkedHashMap<ResourceStockState.Requester,Long>();
            for(int i=0,n=count(in,3*SimulationCapacity.MAX_RESIDENTS);i<n;i++) {
                var client=ResidentAuthorityCodec.owner(in);var kind=OwnerOperationId.Kind.require(in.readUnsignedByte());
                unique(sequences,new ResourceStockState.Requester(client,kind),in.readLong());
            }
            var pending=new LinkedHashMap<CanonicalOwnerId,ResourceStockState.Pending>();
            for(int i=0,n=count(in,SimulationCapacity.MAX_RESIDENTS);i<n;i++) {
                if(!(change(in,0) instanceof ResourceStockChange.Prepared request))throw new IOException("pending resource effect lost its declaration");
                Optional<ResourceStockChange.Observed> observed=Optional.empty();
                if(in.readBoolean()) {
                    if(!(change(in,0) instanceof ResourceStockChange.Observed value))throw new IOException("pending resource effect lost its observation");
                    observed=Optional.of(value);
                }
                unique(pending,request.access().client(),new ResourceStockState.Pending(request,observed));
            }
            var closed=new LinkedHashMap<CanonicalOwnerId,ResourceStockChange.Closed>();
            for(int i=0,n=count(in,SimulationCapacity.MAX_RESIDENTS);i<n;i++) {
                if(!(change(in,0) instanceof ResourceStockChange.Closed value))throw new IOException("resource terminal receipt lost its resolved outcome");
                unique(closed,value.observed().request().access().client(),value);
            }
            var unattempted = new LinkedHashMap<CanonicalOwnerId, ResourceStockChange.Unattempted>();
            for (int i = 0, n = count(in, SimulationCapacity.MAX_RESIDENTS); i < n; i++) {
                if (!(change(in, 0) instanceof ResourceStockChange.Unattempted value)) throw new IOException("unused interaction lost its terminal receipt");
                unique(unattempted, value.request().access().client(), value);
            }
            var cold = new LinkedHashMap<CanonicalOwnerId, ResourceStockColdChange>();
            for (int i = 0, n = count(in, SimulationCapacity.MAX_RESIDENTS); i < n; i++) {
                var value = ResourceStockColdCodec.change(in); unique(cold, value.access().client(), value);
            }
            var stationUses = new LinkedHashMap<CanonicalOwnerId,StationStockCold>();
            for (int i = 0, n = count(in, 4096); i < n; i++) { var value = StationStockCodec.cold(in); unique(stationUses, value.use().producer(), value); }
            var extractions = new LinkedHashMap<CanonicalOwnerId,ResourceExtractionAccrued>();
            for (int i = 0, n = count(in, SimulationCapacity.MAX_RESIDENTS); i < n; i++) { var value = ResourceExtractionCodec.read(in); unique(extractions, value.operation().producer(), value); }
            var cargo = ResourceCargoCodec.state(in);
            long admitted=in.readLong();var nativePending=new LinkedHashMap<Long,ResourceStockNativeState.Pending>();
            for(int i=0,n=count(in,ResourceStockNativeState.MAX_RETAINED);i<n;i++) {
                if(!(ResourceStockNativeCodec.change(in,0) instanceof ResourceStockNativeChange.Prepared request))throw new IOException("native resource pending effect lost its preparation");
                Optional<ResourceStockNativeChange.Observed> observed=Optional.empty();
                if(in.readBoolean()) {
                    if(!(ResourceStockNativeCodec.change(in,0) instanceof ResourceStockNativeChange.Observed value))throw new IOException("native resource pending effect lost its observation");
                    observed=Optional.of(value);
                }
                unique(nativePending,request.operation().sequence(),new ResourceStockNativeState.Pending(request,observed));
            }
            var nativeClosed=new LinkedHashMap<Long,ResourceStockNativeChange.Terminal>();
            for(int i=0,n=count(in,ResourceStockNativeState.MAX_RETAINED);i<n;i++) {
                if(!(ResourceStockNativeCodec.change(in,0) instanceof ResourceStockNativeChange.Terminal value))throw new IOException("native resource closed reply lost its outcome");
                unique(nativeClosed,value.request().operation().sequence(),value);
            }
            return new ResourceStockState(owner,revision,resources,sources,controllers,access,accessSequences,sequences,pending,closed,unattempted,cold,stationUses,
                    new ResourceStockNativeState(admitted,nativePending,nativeClosed),extractions,cargo,mobile,SettlementProductionPlanCodec.assignments(in, schema > WITHOUT_USE));
        });
    }
    private static int count(DataInputStream in,int maximum)throws IOException {return UnitGroupStateCodec.count(in,maximum);}
    private static <K,V>void unique(Map<K,V> map,K key,V value)throws IOException {if(map.putIfAbsent(key,value)!=null)throw new IOException("duplicate resource owner/client");}
    private static int format(DataInputStream in)throws IOException {int schema=in.readUnsignedByte();if(schema!=FORMAT && schema!=WITHOUT_USE)throw new IOException("unsupported resource stock schema");return schema;}
    private interface Writer {void write(DataOutputStream out)throws IOException;}
    private interface Reader<T> {T read(DataInputStream in)throws IOException;}
    private static byte[] write(Writer action) {
        try(var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes)) {
            action.write(out);out.flush();if(bytes.size()>MAX_BYTES)throw new IOException("resource stock encoding bound");return bytes.toByteArray();
        }catch(IOException failure){throw new IllegalArgumentException("resource stock encoding failed",failure);}
    }
    private static <T>T read(byte[] bytes,Reader<T> action) {
        if(bytes==null || bytes.length==0 || bytes.length>MAX_BYTES)throw new IllegalArgumentException("resource stock encoding bound");
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))) {
            T value=action.read(in);if(in.available()!=0)throw new IOException("trailing resource stock bytes");return value;
        }catch(IOException failure){throw new IllegalArgumentException("invalid resource stock encoding",failure);}
    }
}
