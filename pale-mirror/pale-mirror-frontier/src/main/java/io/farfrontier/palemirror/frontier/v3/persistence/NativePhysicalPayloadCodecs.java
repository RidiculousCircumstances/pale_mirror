package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodecs;
import java.util.List;

/** Current physical facts retained by native operation/custody journals.
 * Registration is independent of aggregate simulation processes. */
public final class NativePhysicalPayloadCodecs {
    private NativePhysicalPayloadCodecs() { }
    public static PayloadCodecs create() {
        return PayloadCodecs.merge(ActorBodyPayloadCodecs.create(), SecurityPayloadCodecs.observations(),
                FungibleResourcePayloadCodecs.observationCodecs(),
                new PayloadCodecs(List.of(new ContainerSurfaceTransitionCodec())));
    }
}
