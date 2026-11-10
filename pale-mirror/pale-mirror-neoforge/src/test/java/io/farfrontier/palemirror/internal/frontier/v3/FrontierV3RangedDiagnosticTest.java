package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.JsonParser;
import io.farfrontier.palemirror.frontier.v3.api.CheckpointImage;
import io.farfrontier.palemirror.frontier.v3.api.SimInstant;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierBootstrapper;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState;
import io.farfrontier.palemirror.frontier.v3.model.FrontierWorldStateUpdate;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.assertEquals;

class FrontierV3RangedDiagnosticTest {
    @Test void focusedSecurityCountsExcludeForeignContactsAndDoNotRetainAClearedThreat() {
        var world=new WorldId("frontier:focused-security");
        var state=FrontierWorldState.initial(FrontierBootstrapper.create(world,91L));
        var local=state.bootstrap().settlements().getFirst();var foreign=state.bootstrap().settlements().getLast();
        var target=new io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget(
                io.farfrontier.palemirror.frontier.v3.model.combat.CombatTarget.Kind.PLAYER,
                UUID.fromString("00000000-0000-0000-0000-000000000001"),"pale_mirror:frontier_graybox");
        var security=state.security().offence(local.id(),target.entity(),1)
                .offence(foreign.id(),target.entity(),1).observed(new io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Contact(
                local.id(),target,local.anchor(),1,1));
        security=security.observed(new io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.Contact(
                foreign.id(),target,foreign.anchor(),1,2));
        state=state.withChanges(FrontierWorldStateUpdate.begin().security(security));
        var checkpoint=new CheckpointImage(world,new io.farfrontier.palemirror.frontier.v3.api.Revision(1),
                new SimInstant(1),new byte[]{1},List.of(),List.of());
        var current=JsonParser.parseString(FrontierV3RangedDiagnostic.render(local.id().value(),checkpoint,state)).getAsJsonObject();
        assertEquals(1,current.getAsJsonObject("security").get("contactCount").getAsInt());
        assertEquals(0,current.getAsJsonObject("security").get("respondingGuards").getAsInt());
        state=state.withChanges(FrontierWorldStateUpdate.begin().security(security.contactEnded(
                new io.farfrontier.palemirror.frontier.v3.model.security.SecurityState.ContactKey(local.id(),target))));
        var cleared=JsonParser.parseString(FrontierV3RangedDiagnostic.render(local.id().value(),checkpoint,state)).getAsJsonObject();
        assertEquals(0,cleared.getAsJsonObject("security").get("contactCount").getAsInt());
        assertEquals(1,state.security().contactsIn(foreign.id()).size());
    }
}
