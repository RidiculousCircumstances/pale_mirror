package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;
import io.farfrontier.palemirror.frontier.v3.model.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierPayloadIO.*;
import static io.farfrontier.palemirror.frontier.v3.persistence.FrontierValueCodec.*;

/** Physical container state fact, shared with exact native removal witnesses. */
final class ContainerSurfaceTransitionCodec implements PayloadCodec {
        @Override public String type() { return "frontier.container_surface_transition"; }
        @Override public byte[] encode(FrontierPayload payload) { return encodePayload(output -> {
            ContainerSurfaceTransition transition = (ContainerSurfaceTransition) payload;
            writeSubject(output, transition.containerId()); output.writeByte(transition.status().wireTag());
        }); }
        @Override public FrontierPayload decode(byte[] bytes) { return decodePayload(bytes, input -> {
            var container = readSubject(input).value(); int status = input.readUnsignedByte();
            if (status >= ContainerSurfaceStatus.values().length) throw new IllegalArgumentException("unknown container surface status");
            return new ContainerSurfaceTransition(container, FrontierWireTags.require(ContainerSurfaceStatus.class, status));
        }); }
    }
