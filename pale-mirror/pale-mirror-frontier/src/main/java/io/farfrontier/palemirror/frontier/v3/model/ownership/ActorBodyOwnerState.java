package io.farfrontier.palemirror.frontier.v3.model.ownership;

import io.farfrontier.palemirror.frontier.v3.model.ActorBodyState;
import io.farfrontier.palemirror.frontier.v3.model.WorldBounds;
import java.util.Objects;
import java.util.Optional;

/** One bounded receipt suffices for immediate retries; older callers must reconcile against the current facts. */
public record ActorBodyOwnerState(ActorBodyState body, Optional<ActorBodyOwnerEvent> lastAccepted, Optional<ActorBodyTravel> travel) {
    public ActorBodyOwnerState(ActorBodyState body, Optional<ActorBodyOwnerEvent> lastAccepted) { this(body, lastAccepted, Optional.empty()); }
    public ActorBodyOwnerState {
        Objects.requireNonNull(body); Objects.requireNonNull(lastAccepted); Objects.requireNonNull(travel);
        travel.ifPresent(journey -> journey.require(body));
        if (lastAccepted.filter(event -> !event.owner().equals(body.owner())).isPresent())
            throw new IllegalArgumentException("body receipt belongs to another owner");
    }
    public ActorBodyPose poseAt(long tick) {
        if (travel.isPresent()) {
            var journey = travel.orElseThrow().journey();
            if (journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney geographic)
                return new ActorBodyPose.Transit(geographic.pointAt(tick), geographic.paused());
            if(journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water)
                return new ActorBodyPose.Transit(water.pointAt(tick),water.physicalPoint().isPresent());
            var local = (io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute) journey;
            // The graph's semantic origin may be an edge support. Until the
            // first actual step, the owned fractional contact remains the pose.
            if (local.indexAt(tick) == 0) return new ActorBodyPose.Supported(body.location().contact());
            var surface = local.surfaceAt(tick);
            return new ActorBodyPose.Supported(new io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationContact(surface, surface.x() + .5, surface.y() + 1, surface.z() + .5));
        }
        return body.location().departurePose().map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::pose)
                .orElseGet(()->body.location().coldTransitPoint().<ActorBodyPose>map(point->new ActorBodyPose.Transit(point,true))
                        .orElseGet(()->new ActorBodyPose.Supported(body.location().contact())));
    }

    /** Current and already admitted future supports. Transit has no inferred floor;
     * its declared landing contacts still precede any later removal permission. */
    public boolean retainsSupport(io.farfrontier.palemirror.frontier.v3.model.BlockPosition source, long tick) {
        Objects.requireNonNull(source);
        if (body.location().condition().status() == io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.DEAD) return false;
        long at = travel.map(value -> Math.max(tick, value.journey().departedAtTick())).orElse(tick);
        if (poseAt(at) instanceof ActorBodyPose.Supported supported && supported.contact().support().support().equals(source)) return true;
        if (travel.isEmpty()) return false;
        var journey = travel.orElseThrow().journey();
        if (journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute local) {
            for (int index = local.indexAt(at); index < local.route().size(); index++)
                if (local.route().get(index).support().equals(source)) return true;
            return false;
        }
        if (journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water
                && (water.crossing().entry().support().support().equals(source) || water.crossing().exit().support().support().equals(source))) return true;
        return journey.order().legalStations().stream().anyMatch(station -> station.support().equals(source));
    }
    public long sequence() { return lastAccepted.map(event -> event.predecessorSequence() + 1).orElse(0L); }
    public ActorBodyOwnerState apply(ActorBodyOwnerEvent event, WorldBounds bounds) {
        if (lastAccepted.equals(Optional.of(event))) return this;
        if (sequence() != event.predecessorSequence()
                || lastAccepted.filter(previous -> previous.operation().equals(event.operation())).isPresent())
            throw new IllegalArgumentException("body operation has a stale predecessor or reused identity");
        if (!body.owner().equals(event.owner())) throw new IllegalArgumentException("foreign body recovery operation");
        if(event.change() instanceof ActorBodyOwnerEvent.WaterRetreated retreat){
            if(!travel.equals(Optional.of(retreat.expected())))throw new IllegalArgumentException("water retreat names another traversal");
            var water=((io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney)retreat.expected().journey()).retreat(retreat.atTick());
            return new ActorBodyOwnerState(body,Optional.of(event),Optional.of(new ActorBodyTravel(retreat.expected().grant(),water,Optional.empty())));
        }
        if(event.change() instanceof ActorBodyOwnerEvent.WaterPaused paused) {
            if(!travel.equals(Optional.of(paused.expected())))throw new IllegalArgumentException("water pause names another trajectory");
            paused.expected().vacancy().require(body);
            var water=((io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney)paused.expected().journey()).pause(paused.atTick());
            var moved=new ActorBodyState(body.owner(),body.location().withColdTransit(water.pointAt(paused.atTick())),body.recovery());
            return new ActorBodyOwnerState(moved,Optional.of(event),Optional.of(new ActorBodyTravel(paused.expected().grant(),water,Optional.empty())));
        }
        if(event.change() instanceof ActorBodyOwnerEvent.WaterResumed resumed) {
            if(!travel.equals(Optional.of(resumed.expected())))throw new IllegalArgumentException("water resume names another trajectory");
            resumed.vacancy().require(body);
            var water=((io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney)resumed.expected().journey()).resume(resumed.atTick());
            return new ActorBodyOwnerState(body,Optional.of(event),Optional.of(new ActorBodyTravel(resumed.expected().grant(),water,resumed.vacancy())));
        }
        if(event.change() instanceof ActorBodyOwnerEvent.WaterLanded landed) {
            if(!travel.equals(Optional.of(landed.expected()))||!bounds.contains(landed.contact().support().support()))
                throw new IllegalArgumentException("water landing lost its trajectory or world bounds");
            var water=(io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney)landed.expected().journey();
            if(landed.expected().coldAuthority().isPresent()) {
                landed.expected().vacancy().require(body);
                if(!water.arrivedBy(landed.atTick())||!landed.contact().equals(water.targetShore()))throw new IllegalArgumentException("water landing precedes travel");
            }else if(body.recovery().current().isEmpty()||!body.location().contact().equals(landed.contact()))
                throw new IllegalArgumentException("native water landing lacks observed supported contact");
            var moved=new ActorBodyState(body.owner(),body.location().withColdContact(landed.contact()),body.recovery());
            return new ActorBodyOwnerState(moved,Optional.of(event),Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.ColdSettled settled) {
            settled.vacancy().require(body);
            long rise = (long) settled.landing().y() - body.location().supportingSurface().y();
            var profile = body.location().navigationProfile();
            if (travel.isPresent() || !body.location().body().equals(settled.from())
                    || !bounds.contains(settled.landing().support()) || rise > profile.stepUpBlocks()
                    || -rise > io.farfrontier.palemirror.frontier.v3.model.geometry.NavigationBodyGeometry.HARMLESS_FALL_BLOCKS)
                throw new IllegalArgumentException("COLD settling lost its vacant pose or bounded vertical contact");
            var location=settled.contact().map(body.location()::withColdContact).orElseGet(()->body.location().withBody(settled.landing().standingBody()));
            var moved = new ActorBodyState(body.owner(),location, body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.SeatExited exited) {
            var contact = exited.contact(); contact.require(this);
            if (!bounds.contains(contact.destination().support())) throw new IllegalArgumentException("seat exit leaves world bounds");
            var moved = new ActorBodyState(body.owner(), body.location().withBody(contact.destination().standingBody()), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.ColdRecovered recovered) {
            recovered.vacancy().require(body); recovered.request().require(body);
            var next = new ActorBodyState(body.owner(), body.location().withObserved(body.location().body(), body.location().condition().withHealth(recovered.request().after())), body.recovery());
            return new ActorBodyOwnerState(next, Optional.of(event), travel);
        }
        if (event.change() instanceof ActorBodyOwnerEvent.TravelStarted started) {
            if (travel.isPresent()) throw new IllegalArgumentException("body already retains a COLD trajectory");
            started.travel().require(body);
            var journey = started.travel().journey();
            if (journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute local) {
                if (!local.route().getFirst().equals(body.location().supportingSurface()))
                    throw new IllegalArgumentException("COLD departure has another canonical origin");
                for (var surface : local.route()) if (!bounds.contains(surface.support())) throw new IllegalArgumentException("COLD route leaves declared world bounds");
            } else if(journey instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water) {
                if(!body.location().navigationProfile().equals(water.crossing().profile())
                        ||!body.location().contact().equals(water.crossing().entry()))throw new IllegalArgumentException("water departure lacks its exact shore and body profile");
                for(var at:water.crossing().water())if(!bounds.contains(at))throw new IllegalArgumentException("water section leaves world bounds");
                if(started.travel().coldAuthority().isEmpty()&&body.recovery().current().isEmpty())throw new IllegalArgumentException("native water departure lacks a physical incarnation");
            } else {
                var geographic = (io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) journey;
                var point = geographic.pointAt(geographic.departedAtTick()); var contact = body.location().contact();
                if (geographic.paused() || Math.abs(point.x() - contact.x()) > 1e-7 || Math.abs(point.y() - contact.feetY()) > 1e-7
                        || Math.abs(point.z() - contact.z()) > 1e-7)
                    throw new IllegalArgumentException("geographic departure must retain the exact confirmed contact");
                for (var waypoint : geographic.trajectory().corridor().points())
                    if (waypoint.x() < bounds.minX() || waypoint.x() >= bounds.maxXExclusive()
                            || waypoint.z() < bounds.minZ() || waypoint.z() >= bounds.maxZExclusive())
                        throw new IllegalArgumentException("geographic corridor leaves world bounds");
            }
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.of(started.travel()));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicPaused paused) {
            if (!travel.equals(Optional.of(paused.expected()))) throw new IllegalArgumentException("pause names another trajectory");
            var previous = paused.expected();
            var journey = ((io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) previous.journey()).pause(paused.atTick());
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.of(new ActorBodyTravel(previous.grant(), journey, previous.vacancy())));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicContinued continued) {
            if (!travel.equals(Optional.of(continued.expected()))) throw new IllegalArgumentException("continuation lost its paused trajectory");
            continued.expected().vacancy().require(body);
            for (var point : continued.continuation().trajectory().corridor().points())
                if (point.x() < bounds.minX() || point.x() >= bounds.maxXExclusive()
                        || point.z() < bounds.minZ() || point.z() >= bounds.maxZExclusive())
                    throw new IllegalArgumentException("continued corridor leaves world bounds");
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.of(continued.continued()));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicInvalidated invalidated) {
            if (!travel.equals(Optional.of(invalidated.expected()))) throw new IllegalArgumentException("obsolete forecast is no longer current");
            invalidated.expected().vacancy().require(body);
            var origin = ((io.farfrontier.palemirror.frontier.v3.model.navigation.GeographicJourney) invalidated.expected().journey()).trajectory().corridor().points().getFirst();
            var contact = body.location().contact();
            if (Math.abs(origin.x()-contact.x()) > 1e-7 || Math.abs(origin.y()-contact.feetY()) > 1e-7 || Math.abs(origin.z()-contact.z()) > 1e-7)
                throw new IllegalArgumentException("cannot invalidate forecast after a different physical contact");
            return new ActorBodyOwnerState(body, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicApproached approached) {
            if (!travel.equals(Optional.of(approached.expected()))) throw new IllegalArgumentException("approach lost the frozen forecast");
            approached.expected().vacancy().require(body);
            var route = (io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute) approached.local().journey();
            for (var surface : route.route()) if (!bounds.contains(surface.support())) throw new IllegalArgumentException("local forecast approach leaves world bounds");
            var moved = new ActorBodyState(body.owner(), body.location().withColdContact(approached.entry()), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.of(approached.local()));
        }
        if (event.change() instanceof ActorBodyOwnerEvent.GeographicLanded landed) {
            if (!travel.equals(Optional.of(landed.expected())) || !bounds.contains(landed.contact().support().support()))
                throw new IllegalArgumentException("landing lost the retained trajectory or world bounds");
            var moved = new ActorBodyState(body.owner(), body.location().withColdContact(landed.contact()), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if (event.change() instanceof ActorBodyOwnerEvent.TravelCheckpointed checkpoint) {
            if (!travel.equals(Optional.of(checkpoint.expected()))) throw new IllegalArgumentException("body checkpoint names another retained trajectory");
            var surface = ((io.farfrontier.palemirror.frontier.v3.model.navigation.TimedKnownRoute) checkpoint.expected().journey()).route().get(checkpoint.routeIndex());
            var moved = new ActorBodyState(body.owner(), body.location().withBody(io.farfrontier.palemirror.frontier.v3.model.BodyPosition.above(surface)), body.recovery());
            return new ActorBodyOwnerState(moved, Optional.of(event), Optional.empty());
        }
        if(travel.isPresent()&&travel.orElseThrow().journey() instanceof io.farfrontier.palemirror.frontier.v3.model.navigation.WaterJourney water) {
            var retained=travel.orElseThrow();
            if(retained.coldAuthority().isPresent())throw new IllegalArgumentException("native admission must first pause the water clock");
            var moved=event.apply(body,bounds);
            if(moved.location().condition().status()==io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.DEAD)
                return new ActorBodyOwnerState(moved,Optional.of(event),Optional.empty());
            if(event.change() instanceof ActorBodyOwnerEvent.Observed) {
                var point=moved.location().departurePose().map(io.farfrontier.palemirror.frontier.v3.model.execution.ActorDeparturePose::point)
                        .orElseGet(()->{var at=moved.location().contact();return new io.farfrontier.palemirror.frontier.v3.model.navigation.travel.TravelCorridor.Point(at.x(),at.feetY(),at.z());});
                water=water.observe(point,water.departedAtTick());
            }
            return new ActorBodyOwnerState(moved,Optional.of(event),Optional.of(new ActorBodyTravel(retained.grant(),water,Optional.empty())));
        }
        if (travel.isPresent()) throw new IllegalArgumentException("physical admission must first checkpoint the retained COLD trajectory");
        return new ActorBodyOwnerState(event.apply(body, bounds), Optional.of(event), Optional.empty());
    }
}
