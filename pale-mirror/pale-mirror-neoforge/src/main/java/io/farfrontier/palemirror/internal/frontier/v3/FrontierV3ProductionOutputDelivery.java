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

}
