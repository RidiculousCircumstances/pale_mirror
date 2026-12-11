package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;

import java.util.Objects;

/** Exact canonical body state of a resident or bioform, independent of HOT materialization. */
public record ActorLocation(BodyPosition body, ActorCondition condition, ActorKind kind,
                            UnitNavigationProfile navigationProfile,
                            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> departurePose,
                            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> coldContact,
                            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point> coldTransitPoint) {
    public ActorLocation(BodyPosition body,ActorCondition condition,ActorKind kind,UnitNavigationProfile profile,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> nativePose,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact> coldContact){
        this(body,condition,kind,profile,nativePose,coldContact,java.util.Optional.empty());
    }
    /** A declared model position carries no native sub-cell observation. */
    public ActorLocation(BodyPosition body, ActorCondition condition, ActorKind kind, UnitNavigationProfile navigationProfile) {
        this(body,condition,kind,navigationProfile,java.util.Optional.empty(),java.util.Optional.empty());
    }
    public ActorLocation(BodyPosition body, ActorCondition condition, ActorKind kind, UnitNavigationProfile navigationProfile,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> departurePose) {
        this(body,condition,kind,navigationProfile,departurePose,java.util.Optional.empty());
    }
    public ActorLocation {
        Objects.requireNonNull(body, "actor body");
        Objects.requireNonNull(condition, "actor condition");
        Objects.requireNonNull(kind, "declared actor kind");
        Objects.requireNonNull(navigationProfile, "producer-declared navigation profile");
        Objects.requireNonNull(departurePose,"physical departure evidence");
        Objects.requireNonNull(coldContact,"supported model contact");
        Objects.requireNonNull(coldTransitPoint,"spatial model pose");
        if(coldTransitPoint.isPresent()) {
            var at=coldTransitPoint.orElseThrow();
            if(departurePose.isPresent()||coldContact.isPresent()||(int)Math.floor(at.x())!=body.x()
                    ||(int)Math.floor(at.y())!=body.y()||(int)Math.floor(at.z())!=body.z())
                throw new IllegalArgumentException("model transit point competes with another pose or spatial cell");
        }
        if (coldContact.filter(contact -> !contact.support().standingBody().equals(body)
                || contact.x() + navigationProfile.width() / 2 <= contact.support().x()
                || contact.x() - navigationProfile.width() / 2 >= contact.support().x() + 1
                || contact.z() + navigationProfile.width() / 2 <= contact.support().z()
                || contact.z() - navigationProfile.width() / 2 >= contact.support().z() + 1).isPresent()
                || coldContact.isPresent() && departurePose.isPresent())
            throw new IllegalArgumentException("model contact belongs to another cell or competes with native evidence");
        if(departurePose.filter(pose->!pose.position().equals(body)).isPresent())
            throw new IllegalArgumentException("departure pose belongs to another body cell");
    }

    /** Fresh/bootstrap creation from one explicitly semantic support surface. */
    public static ActorLocation standingOn(SurfaceAnchor surface, ActorKind kind,
            UnitNavigationProfile profile) {
        return new ActorLocation(BodyPosition.above(Objects.requireNonNull(surface, "actor surface")), ActorCondition.HEALTHY, kind, profile);
    }

    public ActorLocation withBody(BodyPosition nextBody) { return new ActorLocation(nextBody, condition, kind, navigationProfile,
            body.equals(nextBody)?departurePose:java.util.Optional.empty(),
            body.equals(nextBody)?coldContact:java.util.Optional.empty(),body.equals(nextBody)?coldTransitPoint:java.util.Optional.empty()); }

    public ActorLocation deadAt(BodyPosition nextBody) { return new ActorLocation(nextBody, ActorCondition.dead(), kind, navigationProfile); }

    public ActorLocation withObserved(BodyPosition nextBody, ActorCondition nextCondition) {
        return new ActorLocation(nextBody, nextCondition, kind, navigationProfile,
                body.equals(nextBody)?departurePose:java.util.Optional.empty(),
            body.equals(nextBody)?coldContact:java.util.Optional.empty(),body.equals(nextBody)?coldTransitPoint:java.util.Optional.empty());
    }
    public ActorLocation withPhysicalObservation(BodyPosition nextBody, ActorCondition nextCondition,
            java.util.Optional<io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose> pose) {
        return new ActorLocation(nextBody,nextCondition,kind,navigationProfile,pose);
    }

    /** Last confirmed contact; a body in transit must instead be read through its owner poseAt. */
    public io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact() {
        if(coldTransitPoint.isPresent()||departurePose.filter(pose->!pose.supported()).isPresent())throw new IllegalStateException("transit pose has no supporting contact");
        return coldContact.orElseGet(() -> departurePose.map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::contact)
                .orElseGet(() -> new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(supportingSurface(), body.x() + .5, body.y(), body.z() + .5)));
    }
    public ActorLocation withColdContact(io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact contact) {
        return new ActorLocation(contact.support().standingBody(), condition, kind, navigationProfile, java.util.Optional.empty(), java.util.Optional.of(contact));
    }
    public ActorLocation withColdTransit(io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point point) {
        return new ActorLocation(new BodyPosition((int)Math.floor(point.x()),(int)Math.floor(point.y()),(int)Math.floor(point.z())),
                condition,kind,navigationProfile,java.util.Optional.empty(),java.util.Optional.empty(),java.util.Optional.of(point));
    }
    /** Spatial observation/projection, with no implied floor or service arrival. */
    public io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point point() {
        return coldTransitPoint.orElseGet(()->departurePose.map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::point)
                .orElseGet(()->{var at=contact();return new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(at.x(),at.feetY(),at.z());}));
    }

    /** Explicit semantic support; the retained contact owns exact fractional coordinates. */
    public SurfaceAnchor supportingSurface() { return body.supportingSurface(); }
}
