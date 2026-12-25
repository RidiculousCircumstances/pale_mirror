package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.CanonicalOwnerId;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3OwnedGroundAddressTest {
    @Test void missingOrForgedAddressDimensionsNeverBecomeUnmanagedFallback() {
        var address=new FrontierV3OwnedGroundAddress(new CanonicalOwnerId(new WorldId("test:ground"),CanonicalOwnerId.Kind.RESOURCE_CUSTODY,
                new SubjectId("settlement:ground")),new SubjectId("account:ground"),UUID.randomUUID(),2,3);
        assertEquals(address,FrontierV3OwnedGroundAddress.load(address.save()));
        for(var key:address.save().getAllKeys()) {
            var missing=address.save();missing.remove(key);
            assertThrows(IllegalArgumentException.class,()->FrontierV3OwnedGroundAddress.load(missing),"missing "+key);
        }
        var wrongKind=address.save();wrongKind.putInt("ownerKind",CanonicalOwnerId.Kind.EXACT_CUSTODY.wireTag());
        assertThrows(IllegalArgumentException.class,()->FrontierV3OwnedGroundAddress.load(wrongKind));
        var wrongEpoch=address.save();wrongEpoch.putLong("epoch",0);
        assertThrows(IllegalArgumentException.class,()->FrontierV3OwnedGroundAddress.load(wrongEpoch));
        var future=address.save();future.putInt("format",2);
        assertThrows(IllegalArgumentException.class,()->FrontierV3OwnedGroundAddress.load(future));
    }
}
