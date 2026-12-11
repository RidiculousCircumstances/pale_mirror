package io.farfrontier.palemirror.frontier.v3.model.execution;

import io.farfrontier.palemirror.frontier.v3.model.BodyPosition;
import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import io.farfrontier.palemirror.frontier.v3.model.ownership.ActorBodyPose;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;
import java.util.Objects;

/** Last observed exact pose of one physical incarnation, supported or in transit.
 * This is departure evidence, never a centred arrival or permission to actuate. */
public record ActorDeparturePose(ActorBodyId body, ActorBodyPose pose) {
    public ActorDeparturePose(ActorBodyId body,NavigationContact contact){this(body,new ActorBodyPose.Supported(contact));}
    public ActorDeparturePose { Objects.requireNonNull(body); Objects.requireNonNull(pose); }
    public static ActorDeparturePose transit(ActorBodyId body,TravelCorridor.Point point){return new ActorDeparturePose(body,new ActorBodyPose.Transit(point,true));}
    public TravelCorridor.Point point(){return pose.point();}
    public boolean supported(){return pose instanceof ActorBodyPose.Supported;}
    public NavigationContact contact(){
        if(pose instanceof ActorBodyPose.Supported supported)return supported.contact();
        throw new IllegalStateException("a spatial transit pose has no supporting surface");
    }
    public BodyPosition position() {
        if(pose instanceof ActorBodyPose.Supported supported)return supported.contact().support().standingBody();
        var at=point();return new BodyPosition((int)Math.floor(at.x()),(int)Math.floor(at.y()),(int)Math.floor(at.z()));
    }
    public void requireActor(ActorBodyId observer, BodyPosition position, boolean sameIncarnation) {
        if (!body.actorId().equals(observer.actorId()) || sameIncarnation && !body.equals(observer)
                || !position().equals(position)) throw new IllegalArgumentException("foreign physical departure pose");
    }
}
