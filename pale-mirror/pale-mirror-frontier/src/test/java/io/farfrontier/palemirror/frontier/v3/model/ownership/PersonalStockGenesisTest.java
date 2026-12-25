package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.persistence.ResourceStockCodec;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PersonalStockGenesisTest {
    @Test void initialPossessionsNeedTheExactLocalHumanAndPocketAndSurviveRecovery() {
        var bootstrap = FrontierBootstrapper.create(new WorldId("frontier:personal-input"), 41L);
        var home = bootstrap.settlements().getFirst().id();
        var census = OwnedActorDeclaration.of(bootstrap);
        var person = census.values().stream().filter(actor -> actor.settlementId().equals(home) && actor.profile().isPresent()).findFirst().orElseThrow();
        var other = census.values().stream().filter(actor -> actor.settlementId().equals(home) && actor.profile().isPresent() && !actor.id().equals(person.id())).findFirst().orElseThrow();
        var foreign = census.values().stream().filter(actor -> !actor.settlementId().equals(home) && actor.profile().isPresent()).findFirst().orElseThrow();
        var lot = new ResourceLot(new SubjectId("lot:initial-personal"), home, "minecraft:cobblestone", 1, "explicit-initial-possession", List.of());
        var account = new CustodyAccount(new SubjectId("custody:initial-personal"), new ResourceCustody.Actor(person.id()),
                Map.of(lot.id(), 1), Map.of(), Optional.of(new ActorItemSlot.Pocket(4)));
        var ledger = new FungibleResourceLedger(Map.of(lot.id(), lot), Map.of(), Map.of(account.id(), account), Map.of());
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockGenesis(home, ledger, List.of()), "an actor ID is not its producer declaration");
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockGenesis(home, ledger, List.of(), Map.of(), Map.of(person.id(), other)), "a key cannot replace the declaration identity");
        var foreignAccount = new CustodyAccount(account.id(), new ResourceCustody.Actor(foreign.id()), account.lotQuantities(), Map.of(), account.actorPresentation());
        var foreignLedger = new FungibleResourceLedger(ledger.lots(), Map.of(), Map.of(account.id(), foreignAccount), Map.of());
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockGenesis(home, foreignLedger, List.of(), Map.of(), Map.of(foreign.id(), foreign)),
                "another home's matching human and pocket are not local initial custody");
        var unplaced = new CustodyAccount(account.id(), account.custody(), account.lotQuantities(), Map.of());
        var noPocket = new FungibleResourceLedger(ledger.lots(), Map.of(), Map.of(account.id(), unplaced), Map.of());
        assertThrows(IllegalArgumentException.class, () -> new ResourceStockGenesis(home, noPocket, List.of(), Map.of(), Map.of(person.id(), person)), "initial personal stock must name its real pocket");
        var genesis = new ResourceStockGenesis(home, ledger, List.of(), Map.of(), Map.of(person.id(), person));
        var recovered = ResourceStockCodec.snapshot(ResourceStockCodec.snapshot(genesis.initial(bootstrap.worldId())));
        assertEquals(ledger.accounts(), recovered.resources().accounts());
        assertEquals(ledger.lots(), recovered.resources().lots());
        assertTrue(recovered.resources().bindings().isEmpty(), "logical initial stock is not a forged native observation");
    }
}
