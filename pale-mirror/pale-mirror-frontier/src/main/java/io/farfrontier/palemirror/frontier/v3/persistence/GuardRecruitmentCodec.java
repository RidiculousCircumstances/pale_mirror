package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.combat.CombatMethod;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import java.io.*;
import java.util.*;

/** Closed business events; no callback, ActorRef, route search or duplicate peer state is serialized. */
public final class GuardRecruitmentCodec {
    private static final int FORMAT = 14, WITHOUT_SHIFTS = 13, MAX_BYTES = 64 * 1024 * 1024;
    private GuardRecruitmentCodec() { }
    public static byte[] event(GuardRecruitmentEvent event) {
        return write(out -> {
            out.writeByte(FORMAT);
            if (event instanceof GuardRecruitmentEvent.RouteSelecting selecting) {
                out.writeByte(42); GuardRoutePatrolCodec.selection(out, selecting.selection());
            } else if (event instanceof GuardRecruitmentEvent.RouteSelectionFailed failed) {
                out.writeByte(43); GuardRoutePatrolCodec.selection(out, failed.expected()); out.writeByte(failed.reason().wireTag());
            } else if (event instanceof GuardRecruitmentEvent.RouteObserved observed) {
                out.writeByte(37); TraversalTopologyStateCodec.write(out, observed.route()); FrontierValueCodec.writePosition(out, observed.position()); out.writeBoolean(observed.blocked()); out.writeLong(observed.tick());
            } else if (event instanceof GuardRecruitmentEvent.RouteStarted started) {
                out.writeByte(38); GuardRoutePatrolCodec.mission(out, started.patrol());
            } else if (event instanceof GuardRecruitmentEvent.RouteArrived arrived) {
                out.writeByte(39); CombatWire.id(out, arrived.id()); out.writeLong(arrived.predecessor()); CombatWire.id(out, arrived.actor()); FrontierValueCodec.writePosition(out, arrived.observed().support());
            } else if (event instanceof GuardRecruitmentEvent.RouteMode mode) {
                out.writeByte(40); CombatWire.id(out, mode.id()); out.writeLong(mode.predecessor()); out.writeByte(mode.mode().wireTag());
            } else if (event instanceof GuardRecruitmentEvent.RouteEnded ended) {
                out.writeByte(41); CombatWire.id(out, ended.id()); out.writeLong(ended.predecessor()); out.writeBoolean(ended.obstruction().isPresent());
                if (ended.obstruction().isPresent()) FrontierValueCodec.writePosition(out, ended.obstruction().orElseThrow());
                out.writeBoolean(ended.blocked().isPresent()); if (ended.blocked().isPresent()) out.writeByte(ended.blocked().orElseThrow().wireTag());
            } else if (event instanceof GuardRecruitmentEvent.Opened opened) { out.writeByte(1); offer(out, opened.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Reserved reserved) { out.writeByte(2); ResidentAuthorityCodec.operation(out, reserved.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Rejected rejected) { out.writeByte(3); ResidentAuthorityCodec.operation(out, rejected.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Compensating compensating) { out.writeByte(4); ResidentAuthorityCodec.operation(out, compensating.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Released released) { out.writeByte(5); ResidentAuthorityCodec.operation(out, released.offer()); }
            else if (event instanceof GuardRecruitmentEvent.Appointed appointed) {
                out.writeByte(6); ResidentAuthorityCodec.operation(out, appointed.offer()); ActorExecutionStateCodec.writeId(out, appointed.execution());
            } else if (event instanceof GuardRecruitmentEvent.EquipmentOpened opened) {
                out.writeByte(7); out.writeLong(opened.dutyRevision()); ExactEquipmentCodec.change(out, opened.request());
            } else if (event instanceof GuardRecruitmentEvent.EquipmentRefused refused) {
                out.writeByte(8); ExactEquipmentCodec.change(out, refused.request());
            } else if (event instanceof GuardRecruitmentEvent.EquipmentSettled settled) {
                out.writeByte(9); ExactEquipmentCodec.change(out, settled.closed());
            } else if (event instanceof GuardRecruitmentEvent.ColdHandled handled) {
                out.writeByte(44); CombatWire.id(out, handled.duty()); ExactEquipmentCodec.change(out, handled.closed());
            } else if (event instanceof GuardRecruitmentEvent.RetirementAdvanced advanced) {
                out.writeByte(10); out.writeUTF(advanced.duty().value()); retirement(out, advanced.expected()); phase(out, advanced.phase());
            } else if (event instanceof GuardRecruitmentEvent.Retired retired) {
                out.writeByte(11); out.writeUTF(retired.duty().value()); retirement(out, retired.expected());
            } else if (event instanceof GuardRecruitmentEvent.NativeObserved observed) {
                out.writeByte(12); nativeFact(out, observed.observation());
            } else if (event instanceof GuardRecruitmentEvent.Sighted sighted) {
                out.writeByte(13); CombatWire.actuation(out, sighted.observer()); CombatWire.target(out, sighted.target());
                FrontierValueCodec.writePosition(out, sighted.position()); FrontierValueCodec.writePosition(out, sighted.observerPosition()); out.writeLong(sighted.tick());
            } else if (event instanceof GuardRecruitmentEvent.MissionChanged changed) {
                out.writeByte(14); CombatWire.id(out, changed.duty()); out.writeLong(changed.expectedRevision()); GuardDutyCodec.mission(out, changed.mission());
                out.writeBoolean(changed.response().isPresent()); if (changed.response().isPresent()) SecurityStateCodec.response(out, changed.response().orElseThrow()); out.writeLong(changed.tick());
            } else if (event instanceof GuardRecruitmentEvent.Died died) {
                out.writeByte(15); CombatWire.id(out, died.duty()); ResidentAuthorityCodec.owner(out, died.death().target());
                ResidentAuthorityCodec.owner(out, died.death().publisher()); out.writeLong(died.death().sourceSequence());
                CombatWire.id(out, died.death().body().actorId()); out.writeLong(died.death().body().physicalEpoch()); ExactEquipmentCodec.change(out, died.equipment());
            } else if (event instanceof GuardRecruitmentEvent.StoredDeathOpened opened) {
                out.writeByte(16); CombatWire.id(out, opened.duty()); out.writeLong(opened.dutyRevision()); storedDeath(out, opened.waiting());
            } else if (event instanceof GuardRecruitmentEvent.StoredDeathFinished finished) {
                out.writeByte(17); CombatWire.id(out, finished.duty()); storedDeath(out, finished.waiting());
            } else if (event instanceof GuardRecruitmentEvent.ReturnSelected selected) {
                out.writeByte(18); ResidentAuthorityCodec.owner(out, selected.sponsor()); out.writeLong(selected.policyRevision());
                CombatWire.id(out, selected.duty()); out.writeLong(selected.dutyRevision());
            } else if (event instanceof GuardRecruitmentEvent.StoredRecallOpened opened) {
                out.writeByte(19); ResidentAuthorityCodec.owner(out, opened.sponsor()); out.writeLong(opened.policyRevision());
                CombatWire.id(out, opened.duty()); out.writeLong(opened.dutyRevision()); retirement(out, opened.waiting().release());
            } else if (event instanceof GuardRecruitmentEvent.StoredRecallAdvanced advanced) {
                out.writeByte(20); CombatWire.id(out, advanced.duty()); retirement(out, advanced.expected().release()); phase(out, advanced.phase());
            } else if (event instanceof GuardRecruitmentEvent.StoredRecallRetired retired) {
                out.writeByte(21); CombatWire.id(out, retired.duty()); retirement(out, retired.expected().release());
            } else if (event instanceof GuardRecruitmentEvent.ServiceExitPlanned planned) {
                out.writeByte(22); CombatWire.id(out, planned.duty()); retirement(out, planned.expected()); exit(out, planned.exit());
            } else if (event instanceof GuardRecruitmentEvent.ServiceExitCleared cleared) {
                out.writeByte(23); CombatWire.id(out, cleared.duty()); retirement(out, cleared.expected());
                ActorExecutionStateCodec.writeId(out, cleared.execution()); FrontierValueCodec.writePosition(out, cleared.observed().support());
            } else if (event instanceof GuardRecruitmentEvent.ResponsesAllocated allocated) {
                out.writeByte(24); out.writeLong(allocated.observationRevision()); out.writeLong(allocated.tick());
                out.writeLong(allocated.investigationTicks()); out.writeLong(allocated.harmMemoryTicks()); out.writeInt(allocated.responses().size());
                for (var entry : allocated.responses().entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) SecurityStateCodec.response(out, entry.getValue());
            } else if(event instanceof GuardRecruitmentEvent.StockAccessObserved observed) {
                out.writeByte(25);CombatWire.id(out,observed.duty());stockChange(out,observed.expected());out.writeBoolean(observed.accepted());
            } else if(event instanceof GuardRecruitmentEvent.StockReleaseOpened opened) {
                out.writeByte(26);CombatWire.id(out,opened.duty());stockChange(out,opened.request());out.writeBoolean(opened.death().isPresent());
                if(opened.death().isPresent())ResidentAuthorityCodec.death(out,opened.death().orElseThrow());
            } else if(event instanceof GuardRecruitmentEvent.StockReleaseObserved observed) {
                out.writeByte(27);CombatWire.id(out,observed.duty());stockChange(out,observed.expected());
            } else if(event instanceof GuardRecruitmentEvent.SupplySelected selected) {
                out.writeByte(28);CombatWire.id(out,selected.duty());out.writeLong(selected.dutyRevision());RangedWire.supply(out,selected.supply());ShipmentStateCodec.endpoint(out,selected.endpoint());
            } else if(event instanceof GuardRecruitmentEvent.SupplyPrepared prepared) {
                out.writeByte(29);CombatWire.id(out,prepared.duty());out.writeLong(prepared.dutyRevision());stockChange(out,prepared.request());
            } else if(event instanceof GuardRecruitmentEvent.SupplyRefused refused) {
                out.writeByte(30);CombatWire.id(out,refused.duty());stockChange(out,refused.request());
            } else if(event instanceof GuardRecruitmentEvent.SupplySettled settled) {
                out.writeByte(31);CombatWire.id(out,settled.duty());stockChange(out,settled.closed());
            } else if(event instanceof GuardRecruitmentEvent.SupplyCancelled cancelled) {
                out.writeByte(32);CombatWire.id(out,cancelled.duty());out.writeLong(cancelled.dutyRevision());RangedWire.supply(out,cancelled.expected());
            } else if(event instanceof GuardRecruitmentEvent.ReturnDisposalOpened opened) {
                out.writeByte(33);CombatWire.id(out,opened.duty());out.writeLong(opened.dutyRevision());ExactEquipmentCodec.change(out,opened.request());
            } else if(event instanceof GuardRecruitmentEvent.ReturnDisposalFinished finished) {
                out.writeByte(34);CombatWire.id(out,finished.duty());ExactEquipmentCodec.change(out,finished.request());out.writeBoolean(finished.closed().isPresent());
                if(finished.closed().isPresent())ExactEquipmentCodec.change(out,finished.closed().orElseThrow());
            } else if (event instanceof GuardRecruitmentEvent.SuspendedStock suspended) {
                out.writeByte(35); CombatWire.id(out, suspended.duty()); ResidentAuthorityCodec.change(out, suspended.suspension());
            } else if (event instanceof GuardRecruitmentEvent.Resumed resumed) {
                out.writeByte(36); CombatWire.id(out, resumed.duty()); ResidentAuthorityCodec.grant(out, resumed.grant());
            } else throw new IllegalArgumentException("unsupported guard recruitment event");
        });
    }
    public static GuardRecruitmentEvent event(byte[] bytes) {
        return read(bytes, in -> {
            format(in); int tag = in.readUnsignedByte();
            if (tag == 42) return new GuardRecruitmentEvent.RouteSelecting(GuardRoutePatrolCodec.selection(in));
            if (tag == 43) return new GuardRecruitmentEvent.RouteSelectionFailed(GuardRoutePatrolCodec.selection(in),
                    FrontierWireTags.require(RoutePatrolBlockReason.class, in.readUnsignedByte()));
            if (tag == 44) {
                var duty = CombatWire.id(in);
                if (!(ExactEquipmentCodec.change(in) instanceof ColdEquipmentUse.Closed closed)) throw new IOException("unseen weapon handover lost its typed receipt");
                return new GuardRecruitmentEvent.ColdHandled(duty, closed);
            }
            if (tag == 37) return new GuardRecruitmentEvent.RouteObserved(TraversalTopologyStateCodec.read(in), FrontierValueCodec.readPosition(in), in.readBoolean(), in.readLong());
            if (tag == 38) return new GuardRecruitmentEvent.RouteStarted(GuardRoutePatrolCodec.mission(in));
            if (tag == 39) return new GuardRecruitmentEvent.RouteArrived(CombatWire.id(in), in.readLong(), CombatWire.id(in), new SurfaceAnchor(FrontierValueCodec.readPosition(in)));
            if (tag == 40) return new GuardRecruitmentEvent.RouteMode(CombatWire.id(in), in.readLong(), GuardRoutePatrol.Mode.require(in.readUnsignedByte()));
            if (tag == 41) {
                var id = CombatWire.id(in); long predecessor = in.readLong();
                var position = in.readBoolean() ? Optional.of(FrontierValueCodec.readPosition(in)) : Optional.<BlockPosition>empty();
                var reason = in.readBoolean() ? Optional.of(FrontierWireTags.require(RoutePatrolBlockReason.class, in.readUnsignedByte())) : Optional.<RoutePatrolBlockReason>empty();
                return new GuardRecruitmentEvent.RouteEnded(id, predecessor, position, reason);
            }
            if (tag == 35) {
                var duty = CombatWire.id(in);
                if (!(ResidentAuthorityCodec.change(in) instanceof ResidentAuthorityChange.Acquire acquire)) throw new IOException("untyped guard suspension");
                return new GuardRecruitmentEvent.SuspendedStock(duty, acquire);
            }
            if (tag == 36) return new GuardRecruitmentEvent.Resumed(CombatWire.id(in), ResidentAuthorityCodec.grant(in));
            if(tag==33)return new GuardRecruitmentEvent.ReturnDisposalOpened(CombatWire.id(in),in.readLong(),actorDrop(in));
            if(tag==34) {
                var duty=CombatWire.id(in);var request=actorDrop(in);Optional<EquipmentActorDrop.Closed> closed=Optional.empty();
                if(in.readBoolean()) {
                    if(!(ExactEquipmentCodec.change(in) instanceof EquipmentActorDrop.Closed value))throw new IOException("untyped return disposal closure");closed=Optional.of(value);
                }
                return new GuardRecruitmentEvent.ReturnDisposalFinished(duty,request,closed);
            }
            if(tag==25)return new GuardRecruitmentEvent.StockAccessObserved(CombatWire.id(in),stockChange(in,ResourceStockChange.Borrow.class),in.readBoolean());
            if(tag==26)return new GuardRecruitmentEvent.StockReleaseOpened(CombatWire.id(in),stockChange(in,ResourceStockChange.Release.class),in.readBoolean()?Optional.of(ResidentAuthorityCodec.death(in)):Optional.empty());
            if(tag==27)return new GuardRecruitmentEvent.StockReleaseObserved(CombatWire.id(in),stockChange(in,ResourceStockChange.Release.class));
            if(tag==28)return new GuardRecruitmentEvent.SupplySelected(CombatWire.id(in),in.readLong(),RangedWire.supply(in),ShipmentStateCodec.endpoint(in));
            if(tag==29)return new GuardRecruitmentEvent.SupplyPrepared(CombatWire.id(in),in.readLong(),stockChange(in,ResourceStockChange.Transfer.class));
            if(tag==30)return new GuardRecruitmentEvent.SupplyRefused(CombatWire.id(in),stockChange(in,ResourceStockChange.Transfer.class));
            if(tag==31)return new GuardRecruitmentEvent.SupplySettled(CombatWire.id(in),stockChange(in,ResourceStockChange.Closed.class));
            if(tag==32)return new GuardRecruitmentEvent.SupplyCancelled(CombatWire.id(in),in.readLong(),RangedWire.supply(in));
            if (tag == 24) {
                long observation = in.readLong(), tick = in.readLong(), investigation = in.readLong(), harm = in.readLong();
                int count = in.readInt();
                if (count < 0 || count > io.farfrontier.palemirror.frontier.v3.model.SimulationCapacity.MAX_RESIDENTS) throw new IOException("unbounded response roster");
                var responses = new LinkedHashMap<SubjectId, io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Response>();
                for (int i = 0; i < count; i++) {
                    var response = SecurityStateCodec.response(in);
                    if (responses.putIfAbsent(response.duty(), response) != null) throw new IOException("duplicate response defender");
                }
                return new GuardRecruitmentEvent.ResponsesAllocated(responses, observation, tick, investigation, harm);
            }
            if (tag == 22) return new GuardRecruitmentEvent.ServiceExitPlanned(CombatWire.id(in), retirement(in), exit(in));
            if (tag == 23) return new GuardRecruitmentEvent.ServiceExitCleared(CombatWire.id(in), retirement(in), ActorExecutionStateCodec.readId(in),
                    new SurfaceAnchor(FrontierValueCodec.readPosition(in)));
            if (tag == 18) return new GuardRecruitmentEvent.ReturnSelected(ResidentAuthorityCodec.owner(in), in.readLong(), CombatWire.id(in), in.readLong());
            if (tag == 19) return new GuardRecruitmentEvent.StoredRecallOpened(ResidentAuthorityCodec.owner(in), in.readLong(), CombatWire.id(in), in.readLong(),
                    new GuardRecruitmentState.StoredRecall(retirement(in)));
            if (tag == 20) return new GuardRecruitmentEvent.StoredRecallAdvanced(CombatWire.id(in), new GuardRecruitmentState.StoredRecall(retirement(in)), phase(in));
            if (tag == 21) return new GuardRecruitmentEvent.StoredRecallRetired(CombatWire.id(in), new GuardRecruitmentState.StoredRecall(retirement(in)));
            if (tag == 16) return new GuardRecruitmentEvent.StoredDeathOpened(CombatWire.id(in), in.readLong(), storedDeath(in));
            if (tag == 17) return new GuardRecruitmentEvent.StoredDeathFinished(CombatWire.id(in), storedDeath(in));
            if (tag == 15) {
                var duty = CombatWire.id(in); var target = ResidentAuthorityCodec.owner(in); var publisher = ResidentAuthorityCodec.owner(in); long sequence = in.readLong();
                var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(CombatWire.id(in), in.readLong());
                if (!(ExactEquipmentCodec.change(in) instanceof EquipmentDeath.Closed equipment)) throw new IOException("guard death lost its exact equipment closure");
                return new GuardRecruitmentEvent.Died(duty, new ResidentDeathNotice(target, publisher, sequence, body), equipment);
            }
            if (tag == 12) return new GuardRecruitmentEvent.NativeObserved(nativeFact(in));
            if (tag == 13) return new GuardRecruitmentEvent.Sighted(CombatWire.actuation(in), CombatWire.target(in),
                    FrontierValueCodec.readPosition(in), FrontierValueCodec.readPosition(in), in.readLong());
            if (tag == 14) return new GuardRecruitmentEvent.MissionChanged(CombatWire.id(in), in.readLong(), GuardDutyCodec.mission(in),
                    in.readBoolean() ? Optional.of(SecurityStateCodec.response(in)) : Optional.empty(), in.readLong());
            if (tag == 1) return new GuardRecruitmentEvent.Opened(offer(in));
            if (tag == 7) return new GuardRecruitmentEvent.EquipmentOpened(in.readLong(), transfer(in));
            if (tag == 8) return new GuardRecruitmentEvent.EquipmentRefused(transfer(in));
            if (tag == 9) return new GuardRecruitmentEvent.EquipmentSettled(closed(in));
            if (tag == 10) return new GuardRecruitmentEvent.RetirementAdvanced(new SubjectId(in.readUTF()), retirement(in), phase(in));
            if (tag == 11) return new GuardRecruitmentEvent.Retired(new SubjectId(in.readUTF()), retirement(in));
            var offer = ResidentAuthorityCodec.operation(in);
            return switch (tag) {
                case 2 -> new GuardRecruitmentEvent.Reserved(offer);
                case 3 -> new GuardRecruitmentEvent.Rejected(offer);
                case 4 -> new GuardRecruitmentEvent.Compensating(offer);
                case 5 -> new GuardRecruitmentEvent.Released(offer);
                case 6 -> new GuardRecruitmentEvent.Appointed(offer, ActorExecutionStateCodec.readId(in));
                default -> throw new IOException("unknown guard recruitment event");
            };
        });
    }
    private static void stockChange(DataOutputStream out,ResourceStockChange change)throws IOException {
        var bytes=ResourceStockCodec.event(change);out.writeInt(bytes.length);out.write(bytes);
    }
    private static <T extends ResourceStockChange>T stockChange(DataInputStream in,Class<T> expected)throws IOException {
        int length=in.readInt();if(length<1 || length>MAX_BYTES || length>in.available())throw new IOException("guard stock request bound");
        var value=ResourceStockCodec.event(in.readNBytes(length));
        if(!expected.isInstance(value))throw new IOException("guard stock operation has another declared role");
        return expected.cast(value);
    }
    private static void stock(DataOutputStream out,GuardStockService service)throws IOException {
        stockChange(out,service.access());out.writeByte(switch(service.phase()){case ACQUIRING->1;case ACTIVE->2;case REFUSED->3;case RELEASING->4;case RELEASED->5;});
        out.writeBoolean(service.release().isPresent());if(service.release().isPresent())stockChange(out,service.release().orElseThrow());
        out.writeBoolean(service.supply().isPresent());if(service.supply().isPresent())RangedWire.supply(out,service.supply().orElseThrow());
        out.writeBoolean(service.transfer().isPresent());if(service.transfer().isPresent())stockChange(out,service.transfer().orElseThrow());
        out.writeBoolean(service.lastTransfer().isPresent());if(service.lastTransfer().isPresent()) {
            var completed=service.lastTransfer().orElseThrow();stockChange(out,completed.request());out.writeBoolean(completed.closed().isPresent());
            if(completed.closed().isPresent())stockChange(out,completed.closed().orElseThrow());
        }
    }
    private static GuardStockService stock(DataInputStream in)throws IOException {
        var access=stockChange(in,ResourceStockChange.Borrow.class);
        var phase=switch(in.readUnsignedByte()){case 1->GuardStockService.Phase.ACQUIRING;case 2->GuardStockService.Phase.ACTIVE;case 3->GuardStockService.Phase.REFUSED;
            case 4->GuardStockService.Phase.RELEASING;case 5->GuardStockService.Phase.RELEASED;default->throw new IOException("unknown guard stock phase");};
        var release=in.readBoolean()?Optional.of(stockChange(in,ResourceStockChange.Release.class)):Optional.<ResourceStockChange.Release>empty();
        var supply=in.readBoolean()?Optional.of(RangedWire.supply(in)):Optional.<io.farfrontier.palemirror.frontier.v3.model.combat.RangedSupply>empty();
        var transfer=in.readBoolean()?Optional.of(stockChange(in,ResourceStockChange.Transfer.class)):Optional.<ResourceStockChange.Transfer>empty();
        Optional<GuardStockService.Completion> done=Optional.empty();
        if(in.readBoolean())done=Optional.of(new GuardStockService.Completion(stockChange(in,ResourceStockChange.Transfer.class),in.readBoolean()?Optional.of(stockChange(in,ResourceStockChange.Closed.class)):Optional.empty()));
        return new GuardStockService(access,phase,release,supply,transfer,done);
    }
    static void offer(DataOutputStream out, GuardRecruitmentOffer offer) throws IOException {
        ResidentAuthorityCodec.owner(out, offer.target()); ResidentAuthorityCodec.operation(out, offer.operation());
        FrontierValueCodec.writeString(out, offer.duty().value()); ResidentAuthorityCodec.owner(out, offer.residentAuthority()); out.writeLong(offer.expectedGeneration());
        ResidentAuthorityCodec.owner(out, offer.equipmentOwner()); ExactItemStateCodec.write(out, offer.item()); out.writeLong(offer.equipmentRevision());
        ShipmentStateCodec.endpoint(out, offer.source()); out.writeByte(offer.method().wireTag()); out.writeInt(offer.desiredStaffing());
        out.writeBoolean(offer.stockOwner().isPresent());if(offer.stockOwner().isPresent())ResidentAuthorityCodec.owner(out,offer.stockOwner().orElseThrow());
    }
    static GuardRecruitmentOffer offer(DataInputStream in) throws IOException {
        return new GuardRecruitmentOffer(ResidentAuthorityCodec.owner(in), ResidentAuthorityCodec.operation(in), new SubjectId(FrontierValueCodec.readString(in)),
                ResidentAuthorityCodec.owner(in), in.readLong(), ResidentAuthorityCodec.owner(in), ExactItemStateCodec.read(in), in.readLong(),
                ShipmentStateCodec.endpoint(in), CombatMethod.require(in.readUnsignedByte()), in.readInt(),in.readBoolean()?Optional.of(ResidentAuthorityCodec.owner(in)):Optional.empty());
    }
    public static byte[] snapshot(GuardRecruitmentState state) {
        return write(out -> {
            out.writeByte(FORMAT); ResidentAuthorityCodec.owner(out, state.owner()); out.writeInt(state.policy().staffingLimit()); out.writeInt(state.policy().rangedPercent());
            out.writeInt(state.policy().nightWatchPermille()); out.writeBoolean(state.policy().shifts());
            out.writeLong(state.revision()); out.writeLong(state.acceptedOfferSequence()); out.writeLong(state.lastOperationSequence());
            out.writeInt(state.appointments().size());
            for (var appointment : state.appointments().values().stream().sorted(Comparator.comparing(value -> value.duty().id())).toList()) {
                GuardDutyCodec.write(out, appointment.duty()); ResidentAuthorityCodec.owner(out, appointment.equipmentOwner()); ResidentAuthorityCodec.operation(out, appointment.reservation());
                ShipmentStateCodec.endpoint(out,appointment.equipmentSource());
                out.writeBoolean(appointment.equipmentTransfer().isPresent());
                if (appointment.equipmentTransfer().isPresent()) attempt(out, appointment.equipmentTransfer().orElseThrow());
                out.writeBoolean(appointment.lastEquipment().isPresent());
                if (appointment.lastEquipment().isPresent()) {
                    var done = appointment.lastEquipment().orElseThrow(); attempt(out, done.attempt());
                    out.writeByte(switch (done.result()) { case REFUSED -> 1; case PHYSICAL_CLOSED -> 2; });
                    if (done.closed().isPresent()) ExactEquipmentCodec.change(out, done.closed().orElseThrow());
                }
                out.writeBoolean(appointment.retirement().isPresent());
                if (appointment.retirement().isPresent()) retirement(out, appointment.retirement().orElseThrow());
                out.writeBoolean(appointment.storedDeath().isPresent()); if (appointment.storedDeath().isPresent()) storedDeath(out, appointment.storedDeath().orElseThrow());
                out.writeBoolean(appointment.storedRecall().isPresent()); if (appointment.storedRecall().isPresent()) retirement(out, appointment.storedRecall().orElseThrow().release());
                out.writeBoolean(appointment.stock().isPresent());if(appointment.stock().isPresent())stock(out,appointment.stock().orElseThrow());
                out.writeBoolean(appointment.returnDisposal().isPresent());if(appointment.returnDisposal().isPresent()) {
                    var disposal=appointment.returnDisposal().orElseThrow();ExactEquipmentCodec.change(out,disposal.request());retirement(out,disposal.release());
                }
            }
            out.writeBoolean(state.pending().isPresent());
            if (state.pending().isPresent()) {
                var pending = state.pending().orElseThrow(); offer(out, pending.offer()); ExactEquipmentCodec.change(out, pending.reserve());
                ResidentAuthorityCodec.change(out, pending.acquire()); ExactEquipmentCodec.change(out, pending.release());
                out.writeByte(switch (pending.phase()) { case RESERVING -> 1; case ACQUIRING -> 2; case RELEASING -> 3; });
            }
            out.writeBoolean(state.lastSettled().isPresent());
            if (state.lastSettled().isPresent()) { offer(out, state.lastSettled().orElseThrow().offer()); out.writeBoolean(state.lastSettled().orElseThrow().appointed()); }
            SecurityStateCodec.write(out, state.security()); out.writeBoolean(state.lastNative().isPresent());
            if (state.lastNative().isPresent()) nativeFact(out, state.lastNative().orElseThrow());
            GuardRoutePatrolCodec.state(out, state.routePatrols());
        });
    }
    public static GuardRecruitmentState snapshot(byte[] bytes) {
        return read(bytes, in -> {
            int format = format(in); var owner = ResidentAuthorityCodec.owner(in);
            var policy = format == WITHOUT_SHIFTS ? new GuardRecruitmentState.Policy(in.readInt(), in.readInt())
                    : new GuardRecruitmentState.Policy(in.readInt(), in.readInt(), in.readInt(), in.readBoolean());
            long revision = in.readLong(), accepted = in.readLong(), operation = in.readLong(); int count = in.readInt();
            if (count < 0 || count > policy.staffingLimit()) throw new IOException("guard appointment retention bound");
            var appointments = new LinkedHashMap<SubjectId, GuardRecruitmentState.Appointment>();
            for (int index = 0; index < count; index++) {
                var duty = GuardDutyCodec.read(in); var equipment = ResidentAuthorityCodec.owner(in); var reservation = ResidentAuthorityCodec.operation(in);
                var equipmentSource=ShipmentStateCodec.endpoint(in);
                var waiting = in.readBoolean() ? Optional.of(attempt(in)) : Optional.<GuardRecruitmentState.EquipmentAttempt>empty();
                Optional<GuardRecruitmentState.EquipmentCompletion> completed = Optional.empty();
                if (in.readBoolean()) {
                    var attempt = attempt(in);
                    completed = Optional.of(switch (in.readUnsignedByte()) {
                        case 1 -> new GuardRecruitmentState.EquipmentCompletion(attempt, GuardRecruitmentState.EquipmentResult.REFUSED, Optional.empty());
                        case 2 -> new GuardRecruitmentState.EquipmentCompletion(attempt, GuardRecruitmentState.EquipmentResult.PHYSICAL_CLOSED, Optional.of(closed(in)));
                        default -> throw new IOException("unknown guard equipment completion");
                    });
                }
                var retirement = in.readBoolean() ? Optional.of(retirement(in)) : Optional.<GuardRecruitmentState.Retirement>empty();
                var death = in.readBoolean() ? Optional.of(storedDeath(in)) : Optional.<GuardRecruitmentState.StoredDeath>empty();
                var recall = in.readBoolean() ? Optional.of(new GuardRecruitmentState.StoredRecall(retirement(in))) : Optional.<GuardRecruitmentState.StoredRecall>empty();
                var stock=in.readBoolean()?Optional.of(stock(in)):Optional.<GuardStockService>empty();
                var disposal=in.readBoolean()?Optional.of(new GuardRecruitmentState.ReturnDisposal(actorDrop(in),retirement(in))):Optional.<GuardRecruitmentState.ReturnDisposal>empty();
                var appointment = new GuardRecruitmentState.Appointment(duty, equipment, reservation,equipmentSource, waiting, completed, retirement, death, recall,stock,disposal);
                if (appointments.putIfAbsent(duty.id(), appointment) != null) throw new IOException("duplicate guard appointment");
            }
            Optional<GuardRecruitmentState.Pending> pending = Optional.empty();
            if (in.readBoolean()) {
                var proposal = offer(in); var reserve = ExactEquipmentCodec.change(in); var acquire = ResidentAuthorityCodec.change(in); var release = ExactEquipmentCodec.change(in);
                if (!(reserve instanceof ExactEquipmentChange.Reserve reservation) || !(acquire instanceof ResidentAuthorityChange.Acquire acquisition)
                        || !(release instanceof ExactEquipmentChange.Release compensation)) throw new IOException("guard pending operation has a foreign peer role");
                var phase = switch (in.readUnsignedByte()) {
                    case 1 -> GuardRecruitmentState.Phase.RESERVING; case 2 -> GuardRecruitmentState.Phase.ACQUIRING; case 3 -> GuardRecruitmentState.Phase.RELEASING;
                    default -> throw new IOException("unknown guard recruitment phase");
                };
                pending = Optional.of(new GuardRecruitmentState.Pending(proposal, reservation, acquisition, compensation, phase));
            }
            var settled = in.readBoolean() ? Optional.of(new GuardRecruitmentState.Settled(offer(in), in.readBoolean())) : Optional.<GuardRecruitmentState.Settled>empty();
            var security = SecurityStateCodec.read(in); var nativeFact = in.readBoolean() ? Optional.of(nativeFact(in)) : Optional.<GuardRecruitmentState.NativeFact>empty();
            return new GuardRecruitmentState(owner, policy, revision, accepted, operation, appointments, pending, settled, security, nativeFact, GuardRoutePatrolCodec.state(in));
        });
    }
    private static void nativeFact(DataOutputStream out, GuardRecruitmentState.NativeFact observation) throws IOException {
        out.writeUTF(observation.id().value()); out.writeLong(observation.tick()); out.writeUTF(observation.fact().type());
        var payload = SecurityPayloadCodecs.observations().encode(observation.fact()); out.writeInt(payload.length); out.write(payload);
    }
    private static GuardRecruitmentState.NativeFact nativeFact(DataInputStream in) throws IOException {
        var id = new io.farfrontier.palemirror.frontier.v3.api.CommandId(in.readUTF()); long tick = in.readLong(); var type = in.readUTF(); int size = in.readInt();
        if (size < 0 || size > 65536) throw new IOException("native security fact bound");
        var payload = in.readNBytes(size); if (payload.length != size) throw new EOFException("truncated native security fact");
        var event = SecurityPayloadCodecs.observations().decode(type, payload);
        if (!(event instanceof io.farfrontier.palemirror.frontier.v3.model.security.SecurityEvent security)) throw new IOException("foreign native security fact");
        return new GuardRecruitmentState.NativeFact(id, security, tick);
    }
    private static void attempt(DataOutputStream out, GuardRecruitmentState.EquipmentAttempt attempt) throws IOException {
        out.writeLong(attempt.dutyRevision()); ExactEquipmentCodec.change(out, attempt.request());
        out.writeBoolean(attempt.afterReturn().isPresent()); if (attempt.afterReturn().isPresent()) retirement(out, attempt.afterReturn().orElseThrow());
    }
    private static GuardRecruitmentState.EquipmentAttempt attempt(DataInputStream in) throws IOException {
        long revision = in.readLong(); var request = transfer(in);
        return new GuardRecruitmentState.EquipmentAttempt(revision, request, in.readBoolean() ? Optional.of(retirement(in)) : Optional.empty());
    }
    private static ExactEquipmentChange.Transfer transfer(DataInputStream in) throws IOException {
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Transfer request)) throw new IOException("guard equipment lost its transfer role");
        return request;
    }
    private static ExactEquipmentChange.Closed closed(DataInputStream in) throws IOException {
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Closed closed)) throw new IOException("guard equipment lost its resolved native closure");
        return closed;
    }
    private static void storedDeath(DataOutputStream out, GuardRecruitmentState.StoredDeath waiting) throws IOException {
        var death = waiting.death(); ResidentAuthorityCodec.owner(out, death.target()); ResidentAuthorityCodec.owner(out, death.publisher());
        out.writeLong(death.sourceSequence()); CombatWire.id(out, death.body().actorId()); out.writeLong(death.body().physicalEpoch()); ExactEquipmentCodec.change(out, waiting.loan());
    }
    private static GuardRecruitmentState.StoredDeath storedDeath(DataInputStream in) throws IOException {
        var target = ResidentAuthorityCodec.owner(in); var publisher = ResidentAuthorityCodec.owner(in); long sequence = in.readLong();
        var body = new io.farfrontier.palemirror.frontier.v3.model.execution.ActorBodyId(CombatWire.id(in), in.readLong());
        if (!(ExactEquipmentCodec.change(in) instanceof ExactEquipmentChange.Release release)) throw new IOException("stored death lost its typed release");
        return new GuardRecruitmentState.StoredDeath(new ResidentDeathNotice(target, publisher, sequence, body), release);
    }
    private static void retirement(DataOutputStream out, GuardRecruitmentState.Retirement retirement) throws IOException {
        ExactEquipmentCodec.change(out, retirement.loan()); ResidentAuthorityCodec.change(out, retirement.activity()); phase(out, retirement.phase());
        out.writeBoolean(retirement.exit().isPresent()); if (retirement.exit().isPresent()) exit(out, retirement.exit().orElseThrow());
    }
    private static GuardRecruitmentState.Retirement retirement(DataInputStream in) throws IOException {
        var loan = ExactEquipmentCodec.change(in); var activity = ResidentAuthorityCodec.change(in);
        if (!(loan instanceof ExactEquipmentChange.Release release) || !(activity instanceof ResidentAuthorityChange.Release stop))
            throw new IOException("guard retirement lost its declared resource/activity release roles");
        var phase = phase(in);
        return new GuardRecruitmentState.Retirement(release, stop, phase, in.readBoolean() ? Optional.of(exit(in)) : Optional.empty());
    }
    private static void exit(DataOutputStream out, GuardRecruitmentState.ServiceExit exit) throws IOException {
        var surfaces = exit.boundary().occupiedSurfaces().stream().sorted(Comparator.comparingInt(SurfaceAnchor::x)
                .thenComparingInt(SurfaceAnchor::y).thenComparingInt(SurfaceAnchor::z)).toList();
        out.writeInt(surfaces.size()); for (var surface : surfaces) FrontierValueCodec.writePosition(out, surface.support());
        MovementOrderCodec.write(out, exit.order());
    }
    private static GuardRecruitmentState.ServiceExit exit(DataInputStream in) throws IOException {
        int size = in.readInt(); if (size < 1 || size > io.farfrontier.palemirror.frontier.v3.model.StorageInteractionStations.MAX_STATIONS) throw new IOException("unbounded service exit footprint");
        var surfaces = new HashSet<SurfaceAnchor>();
        for (int index = 0; index < size; index++) if (!surfaces.add(new SurfaceAnchor(FrontierValueCodec.readPosition(in))))
            throw new IOException("duplicate service exit surface");
        return new GuardRecruitmentState.ServiceExit(new io.farfrontier.palemirror.frontier.v3.model.ServiceAccessBoundary(surfaces), MovementOrderCodec.read(in));
    }
    private static void phase(DataOutputStream out, GuardRecruitmentState.RetirementPhase phase) throws IOException {
        out.writeByte(switch (phase) { case RELEASING_LOAN -> 1; case RELEASING_ACTIVITY -> 2; case CHECKPOINTING -> 3; case WAITING_PHYSICAL -> 4; case CLEARING_SERVICE -> 5; });
    }
    private static GuardRecruitmentState.RetirementPhase phase(DataInputStream in) throws IOException {
        return switch (in.readUnsignedByte()) {
            case 1 -> GuardRecruitmentState.RetirementPhase.RELEASING_LOAN; case 2 -> GuardRecruitmentState.RetirementPhase.RELEASING_ACTIVITY;
            case 3 -> GuardRecruitmentState.RetirementPhase.CHECKPOINTING; case 4 -> GuardRecruitmentState.RetirementPhase.WAITING_PHYSICAL;
            case 5 -> GuardRecruitmentState.RetirementPhase.CLEARING_SERVICE;
            default -> throw new IOException("unknown guard retirement phase");
        };
    }
    private static EquipmentActorDrop.Prepared actorDrop(DataInputStream in) throws IOException {
        if(!(ExactEquipmentCodec.change(in) instanceof EquipmentActorDrop.Prepared request))throw new IOException("untyped return disposal preparation");return request;
    }
    private static int format(DataInputStream in) throws IOException {
        int format = in.readUnsignedByte();
        if (format == FORMAT || format == WITHOUT_SHIFTS) return format;
        throw new IOException("unsupported guard recruitment format; create a fresh world");
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    @FunctionalInterface private interface Reader<T> { T read(DataInputStream in) throws IOException; }
    private static byte[] write(Writer writer) {
        try {
            var bytes = new ByteArrayOutputStream(); try (var out = new DataOutputStream(bytes)) { writer.write(out); }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("guard recruitment size bound"); return bytes.toByteArray();
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
    private static <T> T read(byte[] bytes, Reader<T> reader) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("guard recruitment size bound");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            T value = reader.read(in); if (in.available() != 0) throw new IOException("trailing guard recruitment data"); return value;
        } catch (IOException failure) { throw new UncheckedIOException(failure); }
    }
}
