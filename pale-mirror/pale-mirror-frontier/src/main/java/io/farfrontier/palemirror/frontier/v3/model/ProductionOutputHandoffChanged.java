package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Objects;

/** The physical composition relays an addressed durable creation acknowledgement or current departure proof. */
public record ProductionOutputHandoffChanged(ManufacturedEquipmentOrigin request,Stage stage,CanonicalOwnerId receiver,long equipmentRevision) implements FrontierPayload {
    public static final String TYPE="frontier.production_output_handoff_changed";
    public enum Stage { ACKNOWLEDGED,DEPARTED }
    public ProductionOutputHandoffChanged {
        Objects.requireNonNull(request);Objects.requireNonNull(stage);Objects.requireNonNull(receiver);
        if(!receiver.equals(request.owner(request.authority().world().owner().world())) || equipmentRevision<0)
            throw new IllegalArgumentException("production output acknowledgement lost its exact receiving owner/revision");
    }
    @Override public String type(){return TYPE;}
    @Override public boolean requiresDurableBeforeEffect(){return true;}
    public FrontierWorldState apply(FrontierWorldState state,SubjectId subject) {
        var station=request.operation().stationId();var machine=state.productionStations().require(station);
        if(!station.equals(subject) || !request.authority().world().owner().world().equals(state.bootstrap().worldId()))
            throw new IllegalArgumentException("production output receipt belongs to another station/world");
        var current=machine.outputAdmission().orElseThrow(()->new IllegalArgumentException("production output receipt has no retained creation request"));
        if(!current.request().equals(request))throw new IllegalArgumentException("production output receipt changed the retained creation request");
        var next=switch(stage) {
            case ACKNOWLEDGED->machine.acknowledgeOutput(new ExactEquipmentOwnerRecord.Initialized(request.authority().world(),request,request.initial(state.bootstrap().worldId())));
            case DEPARTED->{if(equipmentRevision==0)throw new IllegalArgumentException("unchanged birth cannot prove departure");yield machine.outputDeparted(request);}
        };
        var inventory=stage==Stage.DEPARTED?state.inventory().releaseSlot(IndependentContainerSlot.manufactured(request)):state.inventory();
        return next==machine && inventory==state.inventory()?state:state.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(inventory).productionStations(state.productionStations().with(next)));
    }
}
