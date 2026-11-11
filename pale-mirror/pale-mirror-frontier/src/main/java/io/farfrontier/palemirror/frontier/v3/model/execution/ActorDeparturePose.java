package io.farfrontier.palemirror.frontier.v3.model.execution;

import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import java.util.Objects;

/** Last observed supported sub-cell pose of one exact physical incarnation.
 * This is departure evidence, never a centred arrival or permission to actuate. */
public record ActorDeparturePose(ActorBodyId body, NavigationContact contact) {
    public ActorDeparturePose { Objects.requireNonNull(body); Objects.requireNonNull(contact); }
    public BodyPosition position() { return contact.support().standingBody(); }
    public void requireActor(ActorBodyId observer, BodyPosition position, boolean sameIncarnation) {
        if (!body.actorId().equals(observer.actorId()) || sameIncarnation && !body.equals(observer)
                || !position().equals(position)) throw new IllegalArgumentException("foreign physical departure pose");
    }
}
