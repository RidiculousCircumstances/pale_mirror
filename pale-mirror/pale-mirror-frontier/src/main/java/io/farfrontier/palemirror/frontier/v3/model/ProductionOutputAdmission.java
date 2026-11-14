package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import java.util.Objects;

/** Retained delivery and output-slot handoff; current item facts live only in its independent owner. */
public record ProductionOutputAdmission(ManufacturedEquipmentOrigin request,boolean acknowledged) {
    public ProductionOutputAdmission {Objects.requireNonNull(request);}
    public CanonicalOwnerId target(){return request.owner(request.authority().world().owner().world());}
    public ProductionOutputAdmission acknowledgedBy(ExactEquipmentOwnerRecord.Initialized declaration) {
        if(!declaration.world().equals(request.authority().world()) || !declaration.source().equals(request)
                || !declaration.initial().equals(request.initial(declaration.world().owner().world())))
            throw new IllegalArgumentException("station birth acknowledgement substituted another immutable creation");
        return acknowledged?this:new ProductionOutputAdmission(request,true);
    }
}
