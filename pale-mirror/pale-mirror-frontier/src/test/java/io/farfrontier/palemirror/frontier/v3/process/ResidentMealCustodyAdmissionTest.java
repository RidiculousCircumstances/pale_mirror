package io.farfrontier.palemirror.frontier.v3.process;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResidentMealCustodyAdmissionTest {
    @Test void checkpointedPantryWaitsBeforeMealAdmissionAndCannotReplayAFormerSelection() {
        var initial=FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:meal-custody-admission"),421L));
        var home=initial.bootstrap().settlements().getFirst();var resident=home.residents().getFirst().id();
        var kitchen=home.structures().stream().filter(b->b.kind()==StructureKind.KITCHEN).findFirst().orElseThrow();
        var station=io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingSpatialPlan.of(kitchen).primaryEntrance().interiorConnector();
        var pantry=new SubjectId("container:meal-custody-admission");var account=ReferenceContainerCustody.scopeId(pantry);
        var endpoint=new ShipmentEndpoint.Storage(home.id(),pantry,station,Optional.of(kitchen.id()),station);
        var state=new ResourceStorageDeclared(ContainerRecord.storage(pantry,home.id(),27,StorageBlockKind.CHEST,
                new ResourceStoragePolicy(endpoint,ResourceStorageFilter.all(),100,ResourceStorageRole.WAREHOUSE)),station.support().offset(1,1,0)).apply(initial,home.id());
        var lot=new ResourceLot(new SubjectId("lot:meal-custody-admission"),home.id(),"minecraft:bread",64,"test:pantry",List.of());
        var resources=state.inventory().fungibleResources().issue(lot,new CustodyAccount(account,new ResourceCustody.Container(pantry),Map.of(lot.id(),64),Map.of()));
        resources=resources.rebind(account,1,FungiblePhysicalObservation.bind(resources,account,1,List.of(new FungiblePhysicalObservation.Stack(
                new PhysicalStackAddress.ContainerSlot(new InventoryCustody.ContainerSlot(pantry,0)),"minecraft:bread",64))));
        state=ReferenceContainerCustodyFixtures.observedAndHeld(state.withChanges(FrontierWorldStateUpdate.begin()
                .inventory(state.inventory().withFungibleResources(resources).withSurfaceStatus(pantry,ContainerSurfaceStatus.PREPARED).withSurfaceStatus(pantry,ContainerSurfaceStatus.ACTIVE))
                .humanPopulation(state.humanPopulation().accrueHunger(resident,27000))),pantry);
        var start=ResidentMealProcess.selectSourceAtYield(state,resident,27000).orElseThrow();
        var held=state;assertDoesNotThrow(()->ResidentMealProcess.reduceStarted(held,resident,start));
        var lease=state.replicaCustody().custodyByScope().get(account);
        state=state.withChanges(FrontierWorldStateUpdate.begin().replicaCustody(state.replicaCustody().checkpoint(account,
                lease.authorityEpoch(),lease.expectedCanonicalRevision(),lease.expectedReplicaRevision())));
        assertFalse(ReferenceContainerCustody.blocksCanonicalUse(state,pantry));
        assertFalse(ReferenceContainerCustody.hasOperationalCustody(state,pantry));
        var waiting=state;
        assertTrue(ResidentMealProcess.selectSourceAtYield(waiting,resident,27000).isEmpty());
        assertThrows(IllegalArgumentException.class,()->ResidentMealProcess.reduceStarted(waiting,resident,start));
        assertTrue(waiting.inventory().fungibleResources().claims().isEmpty());
        var codec=new FrontierWorldStateCodec();var restored=codec.decode(codec.encode(waiting));
        assertTrue(ResidentMealProcess.selectSourceAtYield(restored,resident,27000).isEmpty());
    }
}
