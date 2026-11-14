package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import net.minecraft.server.level.ServerLevel;
import java.util.*;
import java.util.concurrent.CompletableFuture;

/** One addressed pending creation per occupied station output. No current-item ledger or retry polling. */
final class FrontierV3ProductionOutputDelivery {
    private record Pending(ManufacturedEquipmentOrigin request,CompletableFuture<FrontierV3SecurityOwners.CreationReceipt> reply) { }
    private final Map<SubjectId,Pending> waiting=new HashMap<>();
    void idle(SubjectId station){waiting.remove(station);}
    void advance(ServerLevel level,FrontierV3ServerRuntime<FrontierWorldState,?> runtime,FrontierV3PersistentHost host,ProductionStations.Machine machine) {
        var retained=machine.outputAdmission().orElseThrow();var request=retained.request();
        if(!request.authority().world().equals(host.worldRegistration()))throw new IllegalStateException("production output belongs to another registered native world");
        if(!retained.acknowledged()) {
            var pending=waiting.get(machine.stationId());
            if(pending==null) {
                var reply=host.admitManufactured(request);waiting.put(machine.stationId(),new Pending(request,reply));
                reply.whenComplete((ignored,failure)->host.outputReady());return;
            }
            if(!pending.request().equals(request))throw new IllegalStateException("station changed its output while waiting for creation acknowledgement");
            if(!pending.reply().isDone())return;
            var receipt=pending.reply().join();var declaration=receipt.declaration();retained.acknowledgedBy(declaration);
            var result=FrontierV3CommandSubmission.submit(runtime,"station-output-owner-ack",machine.stationId().value(),
                    new ProductionOutputHandoffChanged(request,ProductionOutputHandoffChanged.Stage.ACKNOWLEDGED,declaration.initial().owner(),receipt.current().sequence()));
            if(result instanceof CommandResult.Accepted)waiting.remove(machine.stationId());return;
        }
        waiting.remove(machine.stationId());var bindings=host.equipmentBindings();if(bindings==null)return;
        var owner=bindings.equipment().get(retained.target().subject());if(owner==null || owner.failed() || owner.state().isEmpty())return;
        var current=owner.state().orElseThrow();
        if(!current.owner().equals(retained.target()))throw new IllegalStateException("station output has another live resource owner");
        if(current.transfer().isPresent() || current.containerMove().pending().isPresent() || current.death().pending().isPresent()
                || current.groundPickup().pending().isPresent() || current.playerToss().pending().isPresent() || current.groundLoss().active()
                || current.actorDrop().pending().isPresent() || current.combatPending())return;
        if(current.currentItem().filter(item->item.custody().equals(request.item().custody())).isPresent()) {
            FrontierV3ProductionOutputMaterialization.advance(level,runtime,retained,owner,host::outputReady);return;
        }
        if(!FrontierV3ProductionOutputMaterialization.close(level,retained))return;
        var result=FrontierV3CommandSubmission.submit(runtime,"station-output-departed",machine.stationId().value(),new ProductionOutputHandoffChanged(
                request,ProductionOutputHandoffChanged.Stage.DEPARTED,current.owner(),current.revision()));
    }
}
