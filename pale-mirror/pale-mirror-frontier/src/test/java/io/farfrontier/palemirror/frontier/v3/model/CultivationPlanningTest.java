package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.*;
import io.farfrontier.palemirror.frontier.v3.process.*;
import io.farfrontier.palemirror.frontier.v3.persistence.FrontierWorldStateCodec;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CultivationPlanningTest {
    private static CultivationPlanning.Prepared detached(FrontierWorldState state,SubjectId home,long tick) {
        var preparation=CultivationPlanning.prepare(state,home,tick);
        for(int turn=0;turn<65536;turn++) {
            var result=preparation.advance();if(result.isPresent())return result.orElseThrow();
        }
        throw new AssertionError("finite cultivation preparation failed to finish");
    }
    @Test void unfinishedLandSurveySurvivesAnotherCompletionButNeverGrantsStaleGroundAuthority() {
        var state=prepared();var home=new SubjectId("settlement:1");var crop=state.bootstrap().ruleset().fields().cultivationCrop();
        var fields=state.resourceSiteDescriptors().values().stream().filter(f->f.settlementId().equals(home)).toList();
        var first=FieldDevelopmentLand.prepare(state,home,crop,fields,63);
        var second=FieldDevelopmentLand.prepare(state,home,crop,fields,63);
        assertTrue(first.advance(1).isEmpty());assertTrue(second.advance(1).isEmpty());
        FieldDevelopmentLand.Survey completed=null;
        for(int turn=0;turn<65536 && completed==null;turn++)completed=second.advance(13).orElse(null);
        assertNotNull(completed);assertEquals(63,completed.cells().size());
        assertTrue(first.advance(1).isEmpty(),"another publication cannot replace this cursor's retained frontier");
        FieldDevelopmentLand.Survey resumed=null;
        for(int turn=0;turn<65536 && resumed==null;turn++)resumed=first.advance(7).orElse(null);
        assertNotNull(resumed);assertEquals(completed.cells(),resumed.cells());
        var uncertain=state.recordPhysicalDelta(new PhysicalDelta(resumed.cells().getFirst().support().support(),
                PhysicalDeltaKind.UNKNOWN_SCAR,Optional.empty(),Optional.empty(),"fixture:changed-during-survey"));
        assertTrue(resumed.refresh(uncertain,home,fields).isEmpty(),"finishing CPU work cannot authorize changed physical ground");
        var stale=resumed;
        assertThrows(IllegalArgumentException.class,()->stale.require(uncertain,home,fields));
        assertEquals(state.inventory(),uncertain.inventory());
    }
    @Test void preparedLocalChoicePreservesAnotherSettlementsInterveningFieldAndRefreshesItsOwnClock() {
        var home=new SubjectId("settlement:7");var other=new SubjectId("settlement:1");
        var state=AcceptedEconomyFixture.publish(prepared(),home,5000);
        var advice=detached(state,home,5000);assertTrue(advice.supportsConditionalAdmission());
        var remote=state.resourceSiteDescriptors().values().stream().filter(field->field.settlementId().equals(other)).toList();
        var survey=FieldDevelopmentLand.survey(state,other,remote,3);
        assertFalse(survey.cells().isEmpty(),"the intervening operation must really develop remote land");
        var changed=FieldLandAdmission.admit(state,state.resourceSites(),other,remote,survey,
                state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        state=state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(changed.sites()).siteUses(changed.rights()));
        var inventory=state.inventory();
        var accepted=advice.assess(state,home,5001).plan().orElseThrow();
        assertEquals(5001,accepted.sites().cultivation().get(home).atTick());
        for(var id:changed.sites().siteIdsIn(other)) {
            assertEquals(changed.sites().cycle(id),accepted.sites().cycle(id),"local publication cannot overwrite a remote field expansion");
            assertEquals(changed.sites().site(id),accepted.sites().site(id));
        }
        for(var operation:changed.rights().operations().keySet())
            assertEquals(changed.rights().operations().get(operation),accepted.rights().operations().get(operation));
        var next=state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(accepted.sites()).siteUses(accepted.rights()));
        assertEquals(inventory,next.inventory(),"area choice neither harvests food nor consumes equipment");
        assertTrue(advice.assess(next,home,5002).plan().isEmpty(),"a consumed predecessor cannot accept the same review twice");
        assertEquals(next,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(next)));
    }
    @Test void preparedLandRejectsPlayerUncertaintyAndChangedWorkersAndTheAcceptedPlanDeadline() {
        var home=new SubjectId("settlement:7");var state=AcceptedEconomyFixture.publish(prepared(),home,5000);
        var advice=detached(state,home,5000);assertTrue(advice.supportsConditionalAdmission());
        var field=state.resourceSiteDescriptors().values().stream().filter(value->value.settlementId().equals(home)).findFirst().orElseThrow();
        var support=field.layout().cells().getFirst().workstation().support();
        var unknown=state.recordPhysicalDelta(new PhysicalDelta(support,PhysicalDeltaKind.UNKNOWN_SCAR,
                Optional.empty(),Optional.empty(),"fixture:player-changed-prepared-field"));
        assertTrue(advice.assess(unknown,home,5001).plan().isEmpty(),"unknown current terrain must not use an old flood proof");
        var workers=FieldWorkForecast.workers(state,home);assertFalse(workers.isEmpty());
        var worker=workers.getFirst().id();var locations=new HashMap<>(state.actorLocations());
        locations.put(worker,locations.get(worker).deadAt(locations.get(worker).body()));
        var unavailable=state.withChanges(FrontierWorldStateUpdate.begin().actorLocations(locations));
        assertTrue(advice.assess(unavailable,home,5001).plan().isEmpty(),"a lost worker changes the finite productive forecast");
        long deadline=state.companies().goodsTrade().participants().economicState(home).accepted().orElseThrow().reviewAtTick();
        assertTrue(advice.assess(state,home,deadline).plan().isEmpty(),"the economic deadline remains authoritative without a geometry change");
        assertTrue(advice.assess(state,new SubjectId("settlement:1"),5001).plan().isEmpty(),"a prepared choice has one exact settlement owner");
    }
    @Test void registeredConditionalChoiceReplaysFromAFreshDecodedPredecessorWithoutItsPrivateMemo() {
        var home=new SubjectId("settlement:7");var initial=prepared();
        var action=FrontierWorldProcessCatalog.initialSchedule(initial.bootstrap()).stream()
                .filter(value->value.subject().equals(home) && value.kind().equals("frontier.cultivation.review")).findFirst().orElseThrow();
        long tick=action.dueAt().ticks();var state=AcceptedEconomyFixture.publish(initial,home,tick);
        var planner=io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldConfigurationFactory.create(state.bootstrap(),
                io.farfrontier.palemirror.frontier.v3.model.forestry.ForestState.empty()).scheduledPlanner();
        assertThrows(IllegalArgumentException.class,()->planner.advice(state,action,new SimInstant(tick-1)),
                "preparation cannot use a future due action as present execution authority");
        var completion=planner.advice(state,action,new SimInstant(tick)).orElseThrow().prepare();
        var publication=completion.revalidate(state,new SimInstant(tick+1)).orElseThrow();
        assertInstanceOf(io.farfrontier.palemirror.frontier.v3.kernel.ScheduledPreparation.Ready.class,publication);
        var events=publication.prepare().get();
        assertTrue(events.stream().anyMatch(event->event.payload() instanceof CultivationReviewed),"fixture must publish a real land review");
        var codec=new FrontierWorldStateCodec();var decoded=codec.decode(codec.encode(state));
        assertTrue(completion.revalidate(decoded,new SimInstant(tick+1)).isEmpty(),"restart discards unaccepted owner choices");
        var direct=new ModelEventDriver().apply(state,events,tick+1);
        var recovered=new ModelEventDriver().apply(decoded,events,tick+1);
        assertEquals(direct,recovered,"WAL replay cannot depend on an actor cursor or the producer's cached draft");
        assertEquals(tick+1,recovered.resourceSites().cultivation().get(home).atTick());
        assertEquals(state.inventory(),recovered.inventory());
    }
    @Test void ordinaryDescriptorReadsDoNotRediscoverUnchangedLand() {
        var state = prepared(); var home = new SubjectId("settlement:1");
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var first = FieldDevelopmentLand.survey(state, home, fields, 3);
        var reconstructed = fields.stream().map(f -> new ResourceSite(f.id(), f.settlementId(), f.facilityId(), f.kind(), f.layout())).toList();
        assertNotSame(fields.getFirst(), reconstructed.getFirst());
        assertEquals(fields, reconstructed, "a descriptor read changes no field identity, layout or permission");
        assertSame(first.cells().getFirst(), FieldDevelopmentLand.survey(state, home, reconstructed, 3).cells().getFirst(),
                "equivalent descriptor reconstruction cannot require another land search");
    }

    @Test void distantGroundChangesReuseLocalLandButNeverItsOldAdmissionProof() {
        var state = prepared(); var home = new SubjectId("settlement:1");
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var first = FieldDevelopmentLand.survey(state, home, fields, 3);
        var distant = state.withChanges(FrontierWorldStateUpdate.begin().extractionSites(
                state.extractionSites().invalidateGeology(new BlockPosition(300, 63, 300))));
        var current = FieldDevelopmentLand.survey(distant, home, fields, 3);
        assertSame(first.cells().getFirst(), current.cells().getFirst(), "unread remote terrain cannot require another local flood");
        assertThrows(IllegalArgumentException.class, () -> first.require(distant, home, fields));
        assertDoesNotThrow(() -> current.require(distant, home, fields));
    }

    @Test void remoteFieldAdmissionDoesNotRetainOrInvalidateAllWorldPermissions() {
        var state = prepared(); var home = new SubjectId("settlement:1"); var remote = new SubjectId("settlement:7");
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var other = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(remote)).toList();
        var first = FieldDevelopmentLand.survey(state, home, fields, 3);
        var remoteSurvey = FieldDevelopmentLand.survey(state, remote, other, 3);
        var position = remoteSurvey.cells().getFirst().support().support();
        var localRegion = Set.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region.at(first.cells().getFirst().support().support()));
        var remoteRegion = Set.of(io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region.at(position));
        var before = new DevelopmentGroundKnowledge(state);
        var result = FieldLandAdmission.admit(state, state.resourceSites(), remote, other, remoteSurvey,
                state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        var changed = state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(result.sites()).siteUses(result.rights())); var after = new DevelopmentGroundKnowledge(changed);
        assertEquals(before.regionalReadVersion(localRegion), after.regionalReadVersion(localRegion));
        assertNotEquals(before.regionalReadVersion(remoteRegion), after.regionalReadVersion(remoteRegion));
        assertEquals(io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample.Permission.PUBLIC, before.at(position).orElseThrow().permission());
        assertEquals(io.farfrontier.palemirror.frontier.v3.model.geometry.KnownBlockGeometry.Sample.Permission.PROTECTED, after.at(position).orElseThrow().permission());
        assertSame(first.cells().getFirst(), FieldDevelopmentLand.survey(changed, home, fields, 3).cells().getFirst());
        assertThrows(IllegalArgumentException.class, () -> first.require(changed, home, fields));
    }

    @Test void disposingRouteViewsDoesNotInvalidateUnchangedLandFacts() {
        var state = prepared(); var home = new SubjectId("settlement:1");
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var first = FieldDevelopmentLand.survey(state, home, fields, 3);
        var before = KnownPedestrianRouteKnowledge.forSettlement(state, home, List.of()).geometry();
        var settlement = FrontierWorldStateSupport.settlement(state.bootstrap(), home);
        var passages = settlement.structures().stream().filter(facility -> FrontierTraversalPlan.facilityPort(facility).isPresent())
                .flatMap(facility -> Arrays.stream(
                KnownPedestrianRouteKnowledge.Passage.Reach.values()).map(reach ->
                    new KnownPedestrianRouteKnowledge.Passage(facility, reach))).toList();
        assertTrue(passages.size() >= 7);
        // Exercise real bounded view/scope eviction without changing terrain,
        // permissions of the original query, or any canonical world state.
        for (int i = 0; i <= KnownPedestrianRouteKnowledge.MAX_LOCAL_VIEWS; i++) KnownPedestrianRouteKnowledge.forSettlement(state, home,
                List.of(passages.get(i % passages.size()), passages.get(i / passages.size() % passages.size()),
                        passages.get(i / (passages.size() * passages.size()) % passages.size())));
        var after = KnownPedestrianRouteKnowledge.forSettlement(state, home, List.of()).geometry();
        assertNotSame(before, after);
        assertNotSame(before.version(), after.version());
        assertEquals(before.version(), after.version(), "reconstructed geometry retains its complete facts");
        assertSame(first.cells().getFirst(), FieldDevelopmentLand.survey(state, home, fields, 3).cells().getFirst(),
                "disposable route-view eviction cannot trigger a new land discovery");
    }

    @Test void unchangedLandReusesItsSurveyButChangedGroundAndAdmissionStateRemainFenced() {
        var state = prepared(); var home = new SubjectId("settlement:1");
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var first = FieldDevelopmentLand.survey(state, home, fields, 3);
        var actor = state.humanPopulation().residents().keySet().stream().sorted().findFirst().orElseThrow();
        var moved = state.withActorBody(actor, state.actorLocations().get(actor).body().offset(1, 0, 0));
        var again = FieldDevelopmentLand.survey(moved, home, fields, 3);
        assertSame(first.cells().getFirst(), again.cells().getFirst(), "unit motion does not require another land flood");
        assertThrows(IllegalArgumentException.class, () -> first.require(moved, home, fields),
                "reused immutable candidate facts cannot admit an old state's plan");
        var cell = first.cells().getFirst();
        var changed = moved.withChanges(FrontierWorldStateUpdate.begin().extractionSites(
                moved.extractionSites().invalidateGeology(cell.support().support())));
        assertFalse(FieldDevelopmentLand.survey(changed, home, fields, 3).cells().contains(cell),
                "actual revoked ground must be re-evaluated before land can be developed");
    }

    @Test void separatedSoilPatchesShareOneBoundedReachableWorkAreaAndRejectStaleSurveys() {
        var state = prepared(); var home = new SubjectId("settlement:1");
        int initialRights=state.siteUses().grants().size();
        for (int turn = 0; turn < 3; turn++) {
            var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home))
                    .sorted(Comparator.comparing(ResourceSite::id)).toList();
            var survey = FieldDevelopmentLand.survey(state, home, fields, 64);
            assertEquals(64, survey.cells().size());
            var before = state;
            assertThrows(IllegalArgumentException.class, () -> FieldDevelopmentLand.survey(before,
                    new SubjectId("settlement:2"), fields, 64));
            var result = FieldLandAdmission.admit(state, state.resourceSites(), home, fields, survey,
                    state.bootstrap().ruleset().fields().cultivation().orElseThrow());
            assertFalse(result.deferred());
            state = state.withChanges(FrontierWorldStateUpdate.begin().resourceSites(result.sites()).siteUses(result.rights()));
            var next = state;
            assertThrows(IllegalArgumentException.class, () -> FieldLandAdmission.admit(next, next.resourceSites(), home,
                    fields, survey, next.bootstrap().ruleset().fields().cultivation().orElseThrow()));
        }
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        assertEquals(1, fields.size(), "soil islands are not separate worksite declarations");
        assertEquals(256, fields.getFirst().layout().cells().size());
        assertTrue(state.siteUses().grants().size()>initialRights,"real surveyed expansion must claim previously free natural land");
        var operation=new io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Operation(
                io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState.Kind.CULTIVATION,fields.getFirst().id());
        var rights=state.siteUses();
        assertTrue(fields.getFirst().layout().cells().stream().allMatch(cell->rights.permits(operation,home,cell.crop())));
        assertEquals(state,new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state)));
    }

    @Test void miningSettlementCanAdmitRealCoarseGroundWithoutPretendingItIsAlreadyTilled() {
        var state = prepared(); var home = new SubjectId("settlement:1");
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var survey = FieldDevelopmentLand.survey(state, home, fields, 3);
        var land = survey.cells();
        assertFalse(land.isEmpty(), "rocky territory has native-preparable soil");
        assertTrue(land.stream().allMatch(cell -> cell.soil().block().kind().equals("minecraft:coarse_dirt")));
        var admitted = FieldLandAdmission.admit(state, state.resourceSites(), home, fields, survey,
                state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        long coarse = admitted.sites().cycles().values().stream().flatMap(c -> c.layout().cells().stream()
                .map(cell -> c.cell(cell.id()))).filter(cell -> cell.soil() == ResourceFieldCycle.Soil.fromBlock("minecraft:coarse_dirt")).count();
        assertEquals(land.size(), coarse);
        var decoded = new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(state.withResourceSites(admitted.sites())));
        assertEquals(admitted.sites().declarations(), decoded.resourceSites().declarations());
    }

    @Test void registeredReviewExecutesInTheRealEngineAndRetainsItsContinuation() {
        var configuration = io.farfrontier.palemirror.frontier.v3.runtime.FrontierWorldRuntimeDefinition.configuration(
                new WorldId("frontier:cultivation-engine"), 125L, FrontierRulesets.dynamicFarmingGraybox());
        var engine = io.farfrontier.palemirror.frontier.v3.kernel.FrontierEngines.createCanonicalStateAccess(configuration);
        for (int turn = 0; engine.canonicalState().instant().ticks() < 6000; turn++) {
            assertTrue(turn < 10000, "bounded engine integration must advance");
            var now = engine.canonicalState().instant();
            var next = engine.nextScheduledInstantAfter(now).orElse(new SimInstant(6000));
            var result = engine.advanceTo(new SimInstant(Math.min(6000, next.ticks())), new io.farfrontier.palemirror.frontier.v3.kernel.WorkBudget(128, 1024));
            assertEquals(EngineStatus.Kind.ACTIVE, result.status().kind(), result.status().toString());
            engine.compact(result.revision());
        }
        assertFalse(engine.canonicalState().state().resourceSites().cultivation().isEmpty());
        assertEquals(12, engine.checkpoint().schedules().stream().filter(a -> a.kind().equals("frontier.cultivation.review")).count());
        FrontierReadabilityPlan.compile(engine.canonicalState().state(), 0L);
    }
    @Test void economicReviewAdmitsBoundedLandWithoutGrowingPlantsOrAwardingStockAndSurvivesRecovery() {
        var state = prepared(); var home = new SubjectId("settlement:7");
        state = AcceptedEconomyFixture.publish(state, home, 5000);
        var initialSites = state.resourceSites();
        var beforeInventory = state.inventory();
        var plan = CultivationPlanning.read(state, home, 5000);
        assertNotSame(initialSites, plan.sites());
        var review = plan.sites().cultivation().get(home);
        assertNotNull(review);
        var next = state.withResourceSites(plan.sites());
        assertSame(beforeInventory, next.inventory());
        int added = 0;
        for (var site : next.resourceSiteDescriptors().values()) {
            var old = initialSites.cycles().get(site.id());
            var cycle = next.resourceSites().cycle(site.id());
            for (var cell : cycle.layout().cells()) {
                if (old != null && old.layout().cells().contains(cell)) {
                    assertEquals(old.cell(cell.id()), cycle.cell(cell.id()), "planning never destroys or ages existing plants");
                } else {
                    added++; assertEquals(ResourceFieldCycle.Crop.ABSENT, cycle.cell(cell.id()).crop());
                    assertTrue(cycle.cell(cell.id()).soil().cultivable());
                }
            }
        }
        assertTrue(added <= 64);
        var codec = new FrontierWorldStateCodec(); var recovered = codec.decode(codec.encode(next));
        assertEquals(review, recovered.resourceSites().cultivation().get(home));
        assertEquals(next.resourceSites().declarations(), recovered.resourceSites().declarations());
        for (var field : next.resourceSiteDescriptors().values())
            assertEquals(next.resourceSites().cycle(field.id()).sowing(), recovered.resourceSites().cycle(field.id()).sowing());
    }

    @Test void runtimeLandAdmissionExtendsOnlyRealSurveyedTerrainAndRetainsExistingCellIdentities() {
        var home = new SubjectId("settlement:7");
        var state = AcceptedEconomyFixture.publish(prepared(), home, 4000);
        var fields = state.resourceSiteDescriptors().values().stream().filter(f -> f.settlementId().equals(home)).toList();
        var survey = FieldDevelopmentLand.survey(state, home, fields, 3);
        var land = survey.cells();
        assertFalse(land.isEmpty(), "graybox must expose real cultivable adjacent terrain");
        var outcome = FieldLandAdmission.admit(state, state.resourceSites(), home, fields, survey,
                state.bootstrap().ruleset().fields().cultivation().orElseThrow());
        assertTrue(outcome.sites().cycles().values().stream().mapToInt(c -> c.layout().cells().size()).sum()
                > state.resourceSites().cycles().values().stream().mapToInt(c -> c.layout().cells().size()).sum());
        var next = state.withResourceSites(outcome.sites());
        long ordinary = state.companies().goodsTrade().participants().economicState(home).accepted().orElseThrow().reviewAtTick();
        assertEquals(List.of(GoodsParticipantProcess.review(home, ordinary)), SettlementEconomicReviewRequests.changed(state, next, 4001),
                "admitted additional land must not echo into an immediate full economic replan");
        assertFalse(next.companies().goodsTrade().participants().economicState(home).changes()
                .contains(SettlementEconomicPlanningState.Change.CAPACITY));
        var withdrawn = next.withResourceSites(next.resourceSites().planSowing(fields.getFirst().id(), Set.of()));
        assertEquals(List.of(GoodsParticipantProcess.review(home, 4002)), SettlementEconomicReviewRequests.changed(next, withdrawn, 4001),
                "removing future sowing remains a real capacity loss");
        new FrontierWorldStateCodec().decode(new FrontierWorldStateCodec().encode(next));
    }

    @Test void ownedLandUsesCurrentDeclarationsAndRightsWithoutUpdatingHistoricalWorldEconomy() {
        var geometry = prepared(); var home = new SubjectId("settlement:1");
        var fields = geometry.resourceSiteDescriptors().values().stream().filter(field -> field.settlementId().equals(home)).toList();
        var initial = FieldDevelopmentLand.Input.owned(geometry, geometry.resourceSites(), geometry.siteUses(),
                geometry.resourceSites().cycles().entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().layout())));
        var survey = FieldDevelopmentLand.survey(initial, home, fields, 3);
        var admitted = FieldLandAdmission.admit(initial, geometry.resourceSites(), home, geometry.bootstrap().ruleset().fields().cultivationCrop(), fields, survey,
                geometry.bootstrap().ruleset().fields().cultivation().orElseThrow());
        var layouts = admitted.sites().cycles().entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().layout()));
        var current = FieldDevelopmentLand.Input.owned(geometry, admitted.sites(), admitted.rights(), layouts);
        var currentFields = admitted.sites().descriptors(geometry.bootstrap()).values().stream().filter(field -> field.settlementId().equals(home)).toList();
        assertNotEquals(fields, currentFields);
        assertThrows(IllegalArgumentException.class, () -> survey.require(current, home, fields), "a prior survey cannot authorize another admission");
        var next = FieldDevelopmentLand.survey(current, home, currentFields, 3);
        assertFalse(next.cells().isEmpty());
        var existing = layouts.values().stream().flatMap(layout -> layout.cells().stream()).map(ResourceFieldLayout.Cell::crop).collect(java.util.stream.Collectors.toSet());
        assertTrue(next.cells().stream().noneMatch(cell -> existing.contains(cell.crop())), "current owned fields protect their actual columns even when geometry retains an older economic image");
        assertThrows(IllegalArgumentException.class, () -> FieldDevelopmentLand.Input.owned(geometry, admitted.sites(), admitted.rights(), Map.of()));
        assertSame(geometry.resourceSites(), initial.resourceSites()); assertSame(admitted.rights(), current.siteUses());
        var areas = new HashMap<>(current.siteUses().areas()); var remote = new SubjectId("land:remote-unrelated");
        areas.put(remote, new SiteUseState.Area(remote, SiteUseState.Kind.CULTIVATION,
                new io.farfrontier.palemirror.frontier.v3.model.geometry.BlockVolume(new BlockPosition(9000, 60, 9000), new BlockPosition(9015, 90, 9015)), Set.of(home)));
        var rights = new SiteUseState(current.siteUses().revision() + 1, areas, current.siteUses().grants(), current.siteUses().operations());
        var unrelated = FieldDevelopmentLand.Input.owned(geometry, admitted.sites(), rights, layouts);
        assertTrue(next.refreshSelected(unrelated, home, currentFields).isPresent(), "unrelated available land cannot cancel a valid selected admission");
    }

    static FrontierWorldState prepared() {
        var state = FrontierWorldState.initial(FrontierBootstrapper.create(new WorldId("frontier:cultivation"), 125L,
                FrontierRulesets.dynamicFarmingGraybox()));
        for (var id : state.resourceSites().sites().keySet().stream().sorted().toList()) {
            var events = ResourceSiteProcess.planPreparation(state, ResourceSiteProcess.preparation(id, 4000));
            state = ResourceSiteProcess.reducePreparationStarted(state, id, (ResourceSitePreparationStarted) events.getFirst().payload());
            state = ResourceSiteProcess.reducePrepared(state, id, (ResourceSitePrepared) events.get(1).payload());
        }
        return state;
    }
}
