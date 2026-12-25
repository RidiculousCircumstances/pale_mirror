package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact;
import io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor;
import java.util.Objects;

/** One as-of body projection. Only Supported has a semantic contact; transit is never an arrival. */
public sealed interface ActorBodyPose permits ActorBodyPose.Supported, ActorBodyPose.Transit {
    TravelCorridor.Point point();
    record Supported(NavigationContact contact) implements ActorBodyPose {
        public Supported { Objects.requireNonNull(contact); }
        @Override public TravelCorridor.Point point() { return new TravelCorridor.Point(contact.x(), contact.feetY(), contact.z()); }
    }
    record Transit(TravelCorridor.Point point, boolean paused) implements ActorBodyPose {
        public Transit { Objects.requireNonNull(point); }
    }
}
