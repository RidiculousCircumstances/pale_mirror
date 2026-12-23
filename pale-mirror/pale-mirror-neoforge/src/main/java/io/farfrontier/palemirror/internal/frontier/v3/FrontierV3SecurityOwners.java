package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region;
import io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.frontier.v3.model.forestry.*;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.internal.frontier.v3.ownership.*;
import java.util.*;
import org.apache.pekko.actor.typed.*;
import org.apache.pekko.actor.typed.javadsl.*;

/** Explicit local security addresses. Publications are read models; persistent children alone mutate their facts. */
final class FrontierV3SecurityOwners {
    record Rules(GuardRecruitmentRules recruitment, ExactEquipmentRules equipment, OwnedCombatRules combat, EncounterRules encounter,ResourceStockRules resources) implements AutoCloseable {
        static Rules create() { return new Rules(new GuardRecruitmentRules(2), new ExactEquipmentRules(2), new OwnedCombatRules(2), new EncounterRules(2),new ResourceStockRules(2)); }
        @Override public void close() { recruitment.close(); equipment.close(); combat.close(); encounter.close();resources.close(); }
    }
    sealed interface Command permits Open, Stop, ChildStopped, Continue, Published, EquipmentPublished, CombatPublished, EconomyPublished,
            ResidentPublished, ActivityPublished, StationPublished, ClinicalPublished, BehaviourPublished, LogisticsPublished, TradePublished, TransportPublished, FinancePublished, CultivationPublished, ForestryPublished, ExtractionPublished,
                LandPublished, EncounterPublished,
                    ResourcePublished,Stopped,
                    EquipmentStopped,EquipmentPage,AdmitEquipment,PeerDeliveryDone,RetryPeerDelivery { }
    record Open(ActorRef<Bindings> reply) implements Command { }
    record Stop() implements Command { }
    private record PeerDeliveryDone(SubjectId home, long token, PersistentSettlementSecurity.PeerRead read, Throwable error) implements Command { }
    private record RetryPeerDelivery(SubjectId home) implements Command { }
    private record PeerKey(CanonicalOwnerId owner, boolean registration) { }

    private record ChildStopped(ActorRef<?> child) implements Command { }
    record AdmitEquipment(ExactEquipmentOwnerRecord.Initialized declaration,ActorRef<CreationReceipt> reply) implements Command { }
    record CreationReceipt(ExactEquipmentOwnerRecord.Initialized declaration,PersistentExactEquipment.Projection current) {
        CreationReceipt {
            if(!declaration.initial().owner().equals(current.state().owner()))throw new IllegalArgumentException("equipment birth receipt has another owner");
        }
    }
    private record Continue() implements Command { }
    private record Published(PersistentSettlementSecurity.Projection projection) implements Command { }
    private record EquipmentPublished(PersistentExactEquipment.Publication publication) implements Command { }
    private record EquipmentPage(List<PersistentExactEquipment.StorageAddress> addresses,Throwable failure) implements Command { }
    private record EquipmentStopped(PersistentExactEquipment.StorageAddress address) implements Command { }
    private record ResourcePublished(PersistentResourceStock.Projection projection) implements Command { }
    private record CombatPublished(PersistentCombat.Projection projection) implements Command { }
    private record EncounterPublished(PersistentEncounter.Projection projection) implements Command { }
    private record EconomyPublished(PersistentSettlementEconomy.Projection projection) implements Command { }
    private record LandPublished(PersistentLandUse.Projection projection) implements Command { }
    private record TradePublished(PersistentTrade.Projection projection) implements Command { }
    private record TransportPublished(PersistentTransport.Projection projection) implements Command { }
    private record FinancePublished(PersistentFinance.Projection projection) implements Command { }
    private record LogisticsPublished(PersistentLogistics.Projection projection) implements Command { }
    private record BehaviourPublished(PersistentResidentBehaviour.Projection projection) implements Command { }
    private record ClinicalPublished(PersistentClinical.Projection projection) implements Command { }
    private record CultivationPublished(PersistentCultivation.Projection projection) implements Command { }
    private record ExtractionPublished(PersistentExtraction.Projection projection) implements Command { }
    private record ForestryPublished(PersistentForestry.Projection projection) implements Command { }
    private record StationPublished(PersistentProductionStation.Projection projection) implements Command { }
    private record ActivityPublished(PersistentSettlementActivity.Projection projection) implements Command { }
    private record ResidentPublished(PersistentResidentAuthority.Projection projection) implements Command { }
    private record Stopped(CanonicalOwnerId owner) implements Command { }
    static final class Handle {
        private final CanonicalOwnerId owner;
        private final ActorRef<PersistentSettlementSecurity.Command> actor;
        private volatile PersistentSettlementSecurity.Projection view;
        private volatile boolean failed;
        private volatile PersistentSettlementSecurity.PeerRead peerRead;
        Optional<PersistentSettlementSecurity.PeerRead> peerRead() { return Optional.ofNullable(peerRead); }
        Handle(CanonicalOwnerId owner, ActorRef<PersistentSettlementSecurity.Command> actor) { this.owner = owner; this.actor = actor; }
        CanonicalOwnerId owner() { return owner; }
        ActorRef<PersistentSettlementSecurity.Command> actor() { return actor; }
        Optional<PersistentSettlementSecurity.Projection> view() { return Optional.ofNullable(view); }
        boolean failed() { return failed; }
        synchronized void published(PersistentSettlementSecurity.Projection publication) {
            if (!publication.state().owner().equals(owner) || publication.sequence() != publication.state().revision()) throw new IllegalArgumentException("foreign security publication");
            if (view != null && publication.sequence() < view.sequence()) return;
            if (view != null && publication.sequence() == view.sequence() && !publication.equals(view)) {
                failed = true; throw new IllegalStateException("security publications disagree at the same sequence");
            }
            view = publication;
        }
    }
    static final class LandHandle {
        final CanonicalOwnerId owner; final ActorRef<PersistentLandUse.Command> actor;
        private volatile PersistentLandUse.Projection view; private volatile boolean failed;
        LandHandle(CanonicalOwnerId owner, ActorRef<PersistentLandUse.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<LandUseOwnerState> state() { return Optional.ofNullable(view).map(PersistentLandUse.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentLandUse.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().rights().revision()) throw new IllegalArgumentException("foreign land publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !next.state().equals(view.state())) throw new IllegalStateException("conflicting land publication");
            view = next;
        }
    }
    record ForestryColumn(ForestryHandle owner, TreeReference tree) { }
    static final class ForestryHandle {
        java.util.function.Supplier<List<SourceProductionPursuit>> sourcePursuits = List::of;
        final CanonicalOwnerId owner; final ActorRef<PersistentForestry.Command> actor;
        private volatile PersistentForestry.Projection view; private volatile boolean failed;
        ForestryHandle(CanonicalOwnerId owner, ActorRef<PersistentForestry.Command> actor) { this.owner = owner; this.actor = actor; }
        private final Map<SubjectId, UUID> preparingWork = new java.util.concurrent.ConcurrentHashMap<>();
        void prepareColdWork(ForestryJob job, ForestryJob.Execution execution) {
            if (execution.cold().isEmpty() || !execution.worker().controller().equals(owner) || !job.actor().equals(execution.worker().execution().actorId()))
                throw new IllegalArgumentException("COLD forest preparation has another worker or producer");
            var intent = execution.intent(); var old = preparingWork.putIfAbsent(job.actor(), intent);
            if (old != null && !old.equals(intent)) throw new IllegalStateException("forestry worker already has another COLD consequence preparation");
        }
        void completeColdPreparation(SubjectId actor, UUID intent) { preparingWork.remove(actor, intent); }
        boolean coldBusy(SubjectId actor) {
            var job = state().map(value -> value.jobs().get(actor)).orElse(null);
            return preparingWork.containsKey(actor) || job != null && (job.toolRequest().filter(ColdEquipmentUse.Prepared.class::isInstance).isPresent()
                    || job.stock().filter(use -> use instanceof ResourceStockColdChange).isPresent()
                    || job.phase() == ForestryJob.Phase.EFFECT && job.work().orElseThrow().execution().orElseThrow().cold().isPresent());
        }
        Optional<ForestryOwnerState> state() { return Optional.ofNullable(view).map(PersistentForestry.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentForestry.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign forest publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !next.state().equals(view.state())) throw new IllegalStateException("conflicting forest publication");
            view = next;
            next.state().jobs().forEach((actor, job) -> job.work().flatMap(ForestryJob.Work::execution).filter(execution -> execution.cold().isPresent())
                    .ifPresent(execution -> preparingWork.remove(actor, execution.intent())));
        }
    }
    record MiningColumn(ExtractionHandle owner, SubjectId site) { }
    static final class ExtractionHandle {
        java.util.function.Supplier<List<SourceProductionPursuit>> sourcePursuits = List::of;
        java.util.function.LongFunction<List<SourceProductionPursuit>> sourceAdmissions = tick -> List.of();
        final FrontierV3MiningOpportunities opportunities = new FrontierV3MiningOpportunities();
        final CanonicalOwnerId owner; final ActorRef<PersistentExtraction.Command> actor;
        private volatile PersistentExtraction.Projection view; private volatile boolean failed;
        ExtractionHandle(CanonicalOwnerId owner, ActorRef<PersistentExtraction.Command> actor, Runnable supportChanged) { this.owner = owner; this.actor = actor; this.supportChanged = supportChanged; }
        private record ColdPreparation(UUID intent, BlockPosition source) { }
        private final Runnable supportChanged;
        private final Map<SubjectId, ColdPreparation> preparingWork = new java.util.concurrent.ConcurrentHashMap<>();
        synchronized void prepareColdWork(MiningJob job, MiningJob.Execution execution) {
            if (execution.cold().isEmpty() || !execution.worker().controller().equals(owner) || !job.actor().equals(execution.worker().execution().actorId())
                    || !job.work().map(MiningJob.Work::extraction).equals(Optional.of(execution.extraction())))
                throw new IllegalArgumentException("COLD mine preparation has another worker or producer");
            var retained = new ColdPreparation(execution.intent(), execution.extraction().target());
            var old = preparingWork.putIfAbsent(job.actor(), retained);
            if (old != null && !old.equals(retained)) throw new IllegalStateException("mining worker already has another COLD consequence preparation");
        }
        synchronized void completeColdPreparation(SubjectId actor, UUID intent) {
            var before = supportView(); var retained = preparingWork.get(actor);
            if (retained != null && retained.intent().equals(intent) && preparingWork.remove(actor, retained)
                    && !before.equals(supportView())) supportChanged.run();
        }
        record SupportView(ExtractionOwnerState state, Set<BlockPosition> protectedSupports) { }
        synchronized Optional<SupportView> supportView() {
            if (view == null) return Optional.empty();
            var state = view.state(); var result = new HashSet<BlockPosition>();
            preparingWork.values().forEach(value -> result.add(value.source()));
            state.jobs().values().stream().filter(job -> job.phase() == MiningJob.Phase.EFFECT)
                    .flatMap(job -> job.work().stream()).forEach(work -> result.add(work.extraction().target()));
            return Optional.of(new SupportView(state, Set.copyOf(result)));
        }
        boolean coldBusy(SubjectId actor) {
            var job = state().map(value -> value.jobs().get(actor)).orElse(null);
            return preparingWork.containsKey(actor) || job != null && (job.toolRequest().filter(ColdEquipmentUse.Prepared.class::isInstance).isPresent()
                    || job.stock().filter(use -> use instanceof ResourceStockColdChange).isPresent()
                    || job.phase() == MiningJob.Phase.EFFECT && job.work().orElseThrow().execution().orElseThrow().cold().isPresent());
        }
        Optional<ExtractionOwnerState> state() { return Optional.ofNullable(view).map(PersistentExtraction.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentExtraction.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign mine publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !next.state().equals(view.state())) throw new IllegalStateException("conflicting mine publication");
            var before = supportView();
            view = next;
            next.state().jobs().forEach((actor, job) -> job.work().flatMap(MiningJob.Work::execution).filter(execution -> execution.cold().isPresent())
                    .ifPresent(execution -> {
                        var pending = preparingWork.get(actor);
                        if (pending != null && pending.intent().equals(execution.intent())) preparingWork.remove(actor, pending);
                    }));
            var after = supportView();
            if (!before.map(SupportView::protectedSupports).equals(after.map(SupportView::protectedSupports))
                    || before.isEmpty() || before.orElseThrow().state().sources() != next.state().sources()) supportChanged.run();
        }
    }
    static final class TradeHandle {
        final CanonicalOwnerId owner; final ActorRef<PersistentTrade.Command> actor;
        volatile boolean opportunity;
        /** Seller-owned, derived warehouse preparation. These requests reserve
         * neither a sale nor resources; logistics remains the physical owner. */
        volatile List<CargoDeliveryNeed> exportDemands = List.of();
        private volatile PersistentTrade.Projection view; private volatile boolean failed;
        TradeHandle(CanonicalOwnerId owner, ActorRef<PersistentTrade.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<TradeOwnerState> state() { return Optional.ofNullable(view).map(PersistentTrade.Projection::state); }
        Optional<PersistentTrade.Projection> view() { return Optional.ofNullable(view); }
        boolean failed() { return failed; }
        synchronized void published(PersistentTrade.Projection next) {
            if (!owner.equals(next.state().owner()) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign trade publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.state().equals(next.state())) throw new IllegalStateException("conflicting trade publication");
            view = next;
        }
    }
    static final class TransportHandle {
        final CanonicalOwnerId owner; final ActorRef<PersistentTransport.Command> actor;
        final Map<CanonicalOwnerId, Set<SubjectId>> offers = new java.util.concurrent.ConcurrentHashMap<>();
        volatile TransportReview.Input input;
        volatile Map<String, Object> routePreparation = Map.of();
        volatile long nativeTick;
        volatile List<SurfaceAnchor> route = List.of();
        volatile io.farfrontier.palemirror.frontier.v3.model.navigation.RouteSpatialIndex routeGeometry;
        final Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.navigation.MovementPermission> spacing = new java.util.concurrent.ConcurrentHashMap<>();
        private volatile PersistentTransport.Projection view; private volatile boolean failed;
        TransportHandle(CanonicalOwnerId owner, ActorRef<PersistentTransport.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<TransportOwnerState> state() { return Optional.ofNullable(view).map(PersistentTransport.Projection::state); }
        Optional<PersistentTransport.Projection> view() { return Optional.ofNullable(view); }
        boolean failed() { return failed; }
        synchronized void published(PersistentTransport.Projection next) {
            if (!owner.equals(next.state().owner()) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign transport publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.state().equals(next.state())) throw new IllegalStateException("conflicting transport publication");
            view = next;
        }
    }
    static final class FinanceHandle {
        final CanonicalOwnerId owner; final ActorRef<PersistentFinance.Command> actor;
        private volatile PersistentFinance.Projection view; private volatile boolean failed;
        FinanceHandle(CanonicalOwnerId owner, ActorRef<PersistentFinance.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<FinanceOwnerState> state() { return Optional.ofNullable(view).map(PersistentFinance.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentFinance.Projection next) {
            if (!owner.equals(next.state().owner()) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign money publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.equals(next)) throw new IllegalStateException("conflicting money publication"); view = next;
        }
    }
    static final class LogisticsHandle {
        final CanonicalOwnerId owner; final ActorRef<PersistentLogistics.Command> actor;
        volatile List<CargoDeliveryNeed> demands = List.of();
        volatile java.util.function.Supplier<List<FrontierV3ActivityContinuations.Observation>> continuations = List::of;
        volatile java.util.function.Supplier<List<FrontierV3OwnedLogisticsPlanning.PreparationState>> preparations = List::of;
        volatile java.util.function.Supplier<List<FrontierV3FollowingApproach.Observation>> followingApproaches = List::of;
        volatile java.util.function.Supplier<Optional<FrontierV3OwnedLogistics.DemandPreparationState>> demandPreparation = Optional::empty;
        final Map<SubjectId, FrontierV3PreparedDeparture> departures = new java.util.concurrent.ConcurrentHashMap<>();
        private volatile PersistentLogistics.Projection view; private volatile boolean failed;
        LogisticsHandle(CanonicalOwnerId owner, ActorRef<PersistentLogistics.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<ResourceStockChange> refusedStock() { return Optional.ofNullable(view).flatMap(PersistentLogistics.Projection::refusedStock); }
        Optional<PersistentLogistics.Projection> projection() { return Optional.ofNullable(view); }
        Optional<LogisticsOwnerState> state() { return Optional.ofNullable(view).map(PersistentLogistics.Projection::state); }
        Set<ExactEquipmentChange> refusedEquipment() { return view == null ? Set.of() : view.refusedEquipment(); }
        boolean failed() { return failed; }
        private final Map<CanonicalOwnerId, Runnable> publicationListeners = new java.util.concurrent.ConcurrentHashMap<>();
        void onPublication(CanonicalOwnerId client, Runnable callback) {
            if (!client.world().equals(owner.world()) || publicationListeners.putIfAbsent(client, Objects.requireNonNull(callback)) != null)
                throw new IllegalArgumentException("duplicate or foreign owner publication subscription");
        }
        synchronized void published(PersistentLogistics.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign logistics publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.state().equals(next.state())) throw new IllegalStateException("conflicting logistics publication");
            boolean changed = view == null || !view.equals(next);
            view = next;
            if (changed) publicationListeners.values().forEach(Runnable::run);
        }
    }
    static final class BehaviourHandle {
        final CanonicalOwnerId owner; final ActorRef<PersistentResidentBehaviour.Command> actor;
        private volatile PersistentResidentBehaviour.Projection view; private volatile boolean failed;
        final Set<SubjectId> readyActors = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private volatile Runnable continuationReady = () -> { };
        BehaviourHandle(CanonicalOwnerId owner, ActorRef<PersistentResidentBehaviour.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<ResidentBehaviourState> state() { return Optional.ofNullable(view).map(PersistentResidentBehaviour.Projection::state); }
        boolean failed() { return failed; }
        void onContinuationReady(Runnable listener) { continuationReady = Objects.requireNonNull(listener); continuationReady.run(); }
        synchronized void published(PersistentResidentBehaviour.Projection next) {
            if (!owner.equals(next.state().owner())) throw new IllegalArgumentException("foreign personal publication");
            if (view != null && view.sequence() > next.sequence()) return;
            if (view != null && view.sequence() == next.sequence() && !view.state().equals(next.state())) throw new IllegalArgumentException("conflicting personal publication");
            view = next; readyActors.addAll(next.changedActors()); continuationReady.run();
        }
    }
    static final class ClinicalHandle {
        final CanonicalOwnerId owner; final ActorRef<PersistentClinical.Command> actor;
        private volatile PersistentClinical.Projection view; private volatile boolean failed;
        ClinicalHandle(CanonicalOwnerId owner, ActorRef<PersistentClinical.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<ResourceStockChange> refusedStock() { return Optional.ofNullable(view).flatMap(PersistentClinical.Projection::refusedStock); }
        Optional<ClinicalOwnerState> state() { return Optional.ofNullable(view).map(PersistentClinical.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentClinical.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign clinical publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.state().equals(next.state())) throw new IllegalStateException("conflicting clinical publication");
            view = next;
        }
    }
    static final class CultivationHandle {
        java.util.function.Supplier<List<SourceProductionPursuit>> sourcePursuits = List::of;
        java.util.function.LongFunction<List<SourceProductionPursuit>> sourceReviews = tick -> List.of();
        final CanonicalOwnerId owner; final ActorRef<PersistentCultivation.Command> actor;
        java.util.function.Supplier<List<FrontierV3OwnedFieldWork.SelectionObservation>> cellSelections = List::of;
        java.util.function.Supplier<Optional<FrontierV3OwnedFieldWork.AdmissionObservation>> workerPreparation = () -> Optional.of(FrontierV3OwnedFieldWork.AdmissionObservation.notObserved());
        private volatile PersistentCultivation.Projection view; private volatile boolean failed;
        volatile UUID processEpoch;
        CultivationHandle(CanonicalOwnerId owner, ActorRef<PersistentCultivation.Command> actor) { this.owner = owner; this.actor = actor; }
        private final Map<SubjectId, UUID> preparingWork = new java.util.concurrent.ConcurrentHashMap<>();
        void prepareColdWork(CultivationJob job, CultivationJob.Execution execution) {
            if (execution.cold().isEmpty() || !execution.worker().controller().equals(owner) || !job.actor().equals(execution.worker().execution().actorId()))
                throw new IllegalArgumentException("COLD field preparation has another worker or producer");
            var intent = job.work().orElseThrow().intent(); var old = preparingWork.putIfAbsent(job.actor(), intent);
            if (old != null && !old.equals(intent)) throw new IllegalStateException("farmer already has another COLD consequence preparation");
        }
        void completeColdPreparation(SubjectId actor, UUID intent) { preparingWork.remove(actor, intent); }
        boolean coldBusy(SubjectId actor) {
            var job = state().map(value -> value.jobs().get(actor)).orElse(null);
            return preparingWork.containsKey(actor) || job != null && (job.toolRequest().filter(request -> request instanceof ColdEquipmentUse.Prepared || request instanceof ExactEquipmentChange.SourceTransfer).isPresent()
                    || job.stock().filter(use -> use.request() instanceof ResourceStockColdChange || use.request() instanceof ResourceStockSourceTransfer).isPresent()
                    || job.phase() == CultivationJob.Phase.EFFECT && job.work().orElseThrow().execution().orElseThrow().cold().isPresent());
        }
        Optional<CultivationOwnerState> state() { return Optional.ofNullable(view).map(PersistentCultivation.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentCultivation.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign cultivation publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !next.state().equals(view.state())) throw new IllegalStateException("conflicting cultivation publication");
            if (next.processEpoch() != null) processEpoch = next.processEpoch();
            view = next;
            next.state().jobs().forEach((actor, job) -> job.work().filter(work -> work.execution().flatMap(CultivationJob.Execution::cold).isPresent())
                    .ifPresent(work -> preparingWork.remove(actor, work.intent())));
        }
    }
    static final class ActivityHandle {
        final CanonicalOwnerId owner;
        final ActorRef<PersistentSettlementActivity.Command> actor;
        volatile java.util.function.Supplier<List<FrontierV3OwnedProductionPlanning.PreparationState>> workerPreparations = List::of;
        private volatile PersistentSettlementActivity.Projection view;
        private volatile boolean failed;
        private final ResourceHandle stock;
        ActivityHandle(CanonicalOwnerId owner, ActorRef<PersistentSettlementActivity.Command> actor, ResourceHandle stock) {
            this.owner = owner; this.actor = actor; this.stock = stock;
            if (!owner.world().equals(stock.owner.world()) || !owner.subject().equals(stock.owner.subject()))
                throw new IllegalArgumentException("household activity has another declared stock participant");
        }
        Optional<SettlementActivityState> state() { return Optional.ofNullable(view).map(PersistentSettlementActivity.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentSettlementActivity.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign household publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !next.state().equals(view.state())) throw new IllegalStateException("conflicting household publication");
            stock.activityCold(owner, next.state().stock().map(SettlementActivityState.StockUse::request)
                    .filter(ResourceStockColdChange.class::isInstance).map(ResourceStockColdChange.class::cast));
            view = next;
        }
    }
    static final class StationHandle {
        volatile java.util.function.Supplier<Optional<OwnerWait>> reviewWait = Optional::empty;
        final CanonicalOwnerId owner;
        final ResourceHandle stock;
        final ActorRef<PersistentProductionStation.Command> actor;
        private volatile PersistentProductionStation.Projection view;
        private volatile boolean failed;
        private final Map<CanonicalOwnerId, Runnable> lifecycleListeners = new java.util.concurrent.ConcurrentHashMap<>();
        StationHandle(CanonicalOwnerId owner, ResourceHandle stock, ActorRef<PersistentProductionStation.Command> actor) { this.owner = owner; this.stock = stock; this.actor = actor; }
        Optional<ProductionStationOwnerState> state() { return Optional.ofNullable(view).map(PersistentProductionStation.Projection::state); }
        boolean failed() { return failed; }
        void onLifecycleChange(CanonicalOwnerId client, Runnable callback) {
            if (!client.world().equals(owner.world()) || lifecycleListeners.putIfAbsent(client, Objects.requireNonNull(callback)) != null)
                throw new IllegalArgumentException("duplicate or foreign station lifecycle subscription");
        }
        void lifecycleChanged() { lifecycleListeners.values().forEach(Runnable::run); }
        private final Map<CanonicalOwnerId, Runnable> publicationListeners = new java.util.concurrent.ConcurrentHashMap<>();
        void onPublication(CanonicalOwnerId client, Runnable callback) {
            if (!client.world().equals(owner.world()) || publicationListeners.putIfAbsent(client, Objects.requireNonNull(callback)) != null)
                throw new IllegalArgumentException("duplicate or foreign owner publication subscription");
        }
        synchronized void published(PersistentProductionStation.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign machine publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.equals(next)) throw new IllegalStateException("conflicting station publication");
            boolean changed = view == null || !view.equals(next);
            view = next;
            if (changed) publicationListeners.values().forEach(Runnable::run);
        }
    }
    static final class EconomyHandle {
        volatile Map<String, Object> productionPreparation = Map.of();
        volatile Map<String, Object> productionSourceInvalidation = Map.of();
        volatile java.util.function.Supplier<List<FrontierV3OwnedProductionAllocation.PreparationState>> executionPreparations = List::of;
        volatile java.util.function.Supplier<Optional<FrontierV3ProductionPlanDelivery.Observation>> planDelivery = Optional::empty;
        volatile Map<String, Object> productionExecution = Map.of();
        final CanonicalOwnerId owner;
        final ActorRef<PersistentSettlementEconomy.Command> actor;
        private record Assessment(SettlementProductionPlan plan, OwnedProductionDemand.Result demand, Set<SubjectId> organizers) {
            Assessment(SettlementProductionPlan plan, OwnedProductionDemand.Result demand) {
                this(plan, demand, demand.sourcingSelections().stream().flatMap(value -> value.preparationGroup().stream())
                        .collect(java.util.stream.Collectors.toUnmodifiableSet()));
            }
        }
        private record Publication(PersistentSettlementEconomy.Projection view, Assessment assessment) { }
        private volatile Publication publication;
        private volatile ProductionForecast forecast;
        private final FrontierV3ForecastUse forecastUse = new FrontierV3ForecastUse();
        private volatile ProductionForecast.FoodCapacity foodCapacity;
        private Assessment prepared;
        private volatile boolean failed;
        EconomyHandle(CanonicalOwnerId owner, ActorRef<PersistentSettlementEconomy.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<PersistentSettlementEconomy.Projection> ownerPublication() {
            var current = publication; return current == null ? Optional.empty() : Optional.of(current.view());
        }
        Optional<SettlementEconomyState> state() {
            var current = publication;
            return current == null ? Optional.empty() : Optional.of(current.view().state());
        }
        boolean failed() { return failed; }
        Optional<OwnedProductionDemand.Result> productionAssessment(SettlementProductionPlan expected) {
            var current = publication;
            return current != null && current.assessment() != null && current.assessment().plan().equals(expected)
                    ? Optional.of(current.assessment().demand()) : Optional.empty();
        }
        /** Read one accepted state/advice pair, not two independently changing publications. */
        Optional<OwnedProductionDemand.Result> currentProductionAssessment() {
            var current = publication;
            return current == null || current.assessment() == null ? Optional.empty() : Optional.of(current.assessment().demand());
        }
        /** Membership and full competing choices come from one accepted immutable publication. */
        Optional<OwnedProductionDemand.Result> productionAssessmentForOrganizer(SubjectId organizer) {
            var current = publication;
            return current != null && current.assessment() != null && current.assessment().organizers().contains(organizer)
                    ? Optional.of(current.assessment().demand()) : Optional.empty();
        }
        Optional<ProductionForecast> forecast(long tick) {
            return Optional.ofNullable(forecast).filter(value -> value.current(tick));
        }
        synchronized boolean forecast(ProductionForecast next, long tick) {
            if (!next.current(tick) || forecast != null && next.asOfTick() <= forecast.asOfTick()) return false;
            forecast = next;
            return true;
        }
        IndependentFoodSupply independentFoodSupply(long tick) {
            return foodCapacity(tick).map(ProductionForecast.FoodCapacity::supply).orElse(IndependentFoodSupply.EMPTY);
        }
        Optional<ProductionForecast.FoodCapacity> foodCapacity(long tick) {
            var complete = forecast(tick).map(ProductionForecast::foodCapacity);
            var partial = Optional.ofNullable(foodCapacity).filter(value -> value.current(tick));
            return partial.filter(value -> complete.isEmpty() || value.asOfTick() > complete.orElseThrow().asOfTick()).or(() -> complete);
        }
        synchronized boolean foodCapacity(ProductionForecast.FoodCapacity next, long tick) {
            var current = foodCapacity(tick);
            // Same-capture refinements are ordered by the current invocation's
            // latest-slot adoption. A full result at that date takes precedence.
            if (!next.current(tick) || forecast != null && next.asOfTick() <= forecast.asOfTick()
                    || current.filter(value -> value.asOfTick() > next.asOfTick() || value.equals(next)).isPresent()) return false;
            foodCapacity = next;
            return true;
        }
        Map<String, Integer> sourceCapacity(long tick) {
            return forecast(tick).map(ProductionForecast::sourceCapacity).orElse(Map.of());
        }
        Optional<OwnedProductionDemand.FoodOutlook> foodOutlook(long tick) {
            return forecast(tick).flatMap(ProductionForecast::outlook);
        }
        IndependentFoodSupply independentFoodSupply(long tick, SubjectId consumer) {
            if (!forecastUse.enabled()) return independentFoodSupply(tick);
            var food = foodCapacity(tick);
            var supply = food.map(ProductionForecast.FoodCapacity::supply).orElse(IndependentFoodSupply.EMPTY);
            forecastUse.read(FrontierV3ForecastUse.Kind.GROUP_RATIONS, consumer, tick,
                    food.isPresent() ? OptionalLong.of(food.orElseThrow().asOfTick()) : OptionalLong.empty(), !supply.capacity().isEmpty());
            return supply;
        }
        Map<String, Integer> sourceCapacity(long tick, SubjectId consumer, FrontierV3ForecastUse.Kind kind) {
            if (!forecastUse.enabled()) return sourceCapacity(tick);
            var current = forecast(tick);
            var capacity = current.map(ProductionForecast::sourceCapacity).orElse(Map.of());
            forecastUse.read(kind, consumer, tick, current.isPresent() ? OptionalLong.of(current.orElseThrow().asOfTick()) : OptionalLong.empty(), !capacity.isEmpty());
            return capacity;
        }
        Optional<OwnedProductionDemand.FoodOutlook> foodOutlook(long tick, SubjectId consumer, FrontierV3ForecastUse.Kind kind) {
            if (!forecastUse.enabled()) return foodOutlook(tick);
            var current = forecast(tick);
            var outlook = current.flatMap(ProductionForecast::outlook);
            forecastUse.read(kind, consumer, tick, current.isPresent() ? OptionalLong.of(current.orElseThrow().asOfTick()) : OptionalLong.empty(), outlook.isPresent());
            return outlook;
        }
        void forecastOnlyRation() { forecastUse.forecastOnlyRation(); }
        Map<String, Object> forecastUseDiagnostic() { return forecastUse.diagnostic(); }
        /** Registration grants no authority. Only a matching accepted owner publication activates it. */
        synchronized void prepared(SettlementProductionPlan plan, OwnedProductionDemand.Result demand) {
            if (!plan.owner().equals(owner)) throw new IllegalArgumentException("foreign prepared economic advice");
            if (prepared != null && !prepared.plan().equals(plan)) throw new IllegalStateException("economic advice already pending");
            prepared = new Assessment(plan, Objects.requireNonNull(demand));
        }
        synchronized void discardPrepared(SettlementProductionPlan plan) {
            if (prepared != null && prepared.plan().equals(plan)) prepared = null;
        }
        synchronized boolean assessed(SettlementProductionPlan plan, OwnedProductionDemand.Result demand) {
            var current = publication;
            if (current == null || current.view().state().production().filter(plan::equals).isEmpty()) return false;
            publication = new Publication(current.view(), new Assessment(plan, demand));
            discardPrepared(plan);
            return true;
        }
        synchronized void published(PersistentSettlementEconomy.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign economic publication");
            var current = publication;
            if (current != null && next.sequence() < current.view().sequence()) return;
            if (current != null && next.sequence() == current.view().sequence() && !current.view().equals(next)) {
                failed = true; throw new IllegalStateException("conflicting economic publications");
            }
            var advice = current == null ? null : current.assessment();
            if (advice != null && next.state().production().filter(advice.plan()::equals).isEmpty()) advice = null;
            if (prepared != null && next.state().production().filter(prepared.plan()::equals).isPresent()) {
                advice = prepared; prepared = null;
            } else if (prepared != null && next.state().production().map(SettlementProductionPlan::sequence).orElse(0L) >= prepared.plan().sequence()) {
                prepared = null;
            }
            publication = new Publication(next, advice);
        }
    }
    static final class EquipmentHandle {
        final ExactEquipmentOrigin seed;
        final CanonicalOwnerId owner;
        final ActorRef<PersistentExactEquipment.Command> actor;
        private final Bindings bindings;
        private volatile PersistentExactEquipment.Projection view;
        private volatile boolean failed;
        private final Map<CanonicalOwnerId, Runnable> listeners = new java.util.concurrent.ConcurrentHashMap<>();
        EquipmentHandle(ExactEquipmentOrigin seed, CanonicalOwnerId owner, ActorRef<PersistentExactEquipment.Command> actor,Bindings bindings) {
            this.seed = seed; this.owner = owner; this.actor = actor;this.bindings=Objects.requireNonNull(bindings);
        }
        Optional<ExactEquipmentState> state() { return Optional.ofNullable(view).map(PersistentExactEquipment.Projection::state); }
        boolean failed() { return failed; }
        /** Rebuildable completion subscriptions. Consumers recheck their own operation;
         * a publication does not grant custody, a reservation or physical access. */
        void onChange(CanonicalOwnerId client, Runnable callback) {
            if (!client.world().equals(owner.world())) throw new IllegalArgumentException("equipment listener belongs to another world");
            if (listeners.size() >= ResidentAuthorityState.MAX_CONTROLLERS || listeners.putIfAbsent(client, Objects.requireNonNull(callback)) != null)
                throw new IllegalStateException("duplicate or excessive equipment readiness listener");
        }
        /** Remove only this consumer's exact callback when its target changes. */
        void removeChangeListener(CanonicalOwnerId client, Runnable callback) { listeners.remove(client, callback); }
        private volatile ColdEquipmentUse.Prepared preparingCold;
        private volatile ExactEquipmentChange.SourceTransfer preparingSource;
        void prepareSource(ExactEquipmentChange.SourceTransfer request) {
            if (!owner.equals(request.target()) || preparingSource != null && !preparingSource.equals(request))
                throw new IllegalStateException("another absent-body exact preparation is pending");
            preparingSource = request;
        }
        void completeSource(ExactEquipmentChange.SourceTransfer request) { if (request.equals(preparingSource)) preparingSource = null; }

        void prepareCold(ColdEquipmentUse.Prepared request) {
            if (!owner.equals(request.target())) throw new IllegalArgumentException("COLD item pin has another owner");
            if (preparingCold != null && !preparingCold.equals(request)) throw new IllegalStateException("another COLD item preparation is pending");
            preparingCold = request;
        }
        void completeCold(ColdEquipmentUse.Prepared request) { if (request.equals(preparingCold)) preparingCold = null; }
        boolean preparingCold() { return preparingCold != null || preparingSource != null; }
        Optional<EquipmentContainerMove.Storage> warehouse() {
            return state().flatMap(ExactEquipmentState::currentItem).flatMap(item->item.custody() instanceof InventoryCustody.ContainerSlot slot
                    ?Optional.ofNullable(bindings.equipmentStorages.get(slot.containerId())):Optional.empty());
        }
        synchronized void published(PersistentExactEquipment.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign equipment publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.equals(next)) { failed = true; throw new IllegalStateException("conflicting equipment publications"); }
            if(view!=null && next.sequence()==view.sequence())return;
            // Direct acknowledgements may publish before the directory receives
            // its queued event. Update the incoming edges at this single publication
            // boundary, before exposing the new view to another native callback.
            var before=view==null?Set.<SubjectId>of():Bindings.equipmentActors(view.state());var after=Bindings.equipmentActors(next.state());
            var prior = view == null ? null : view.state();
            bindings.equipmentActors(this,before,after);
            bindings.equipmentContainers(this, view == null ? null : view.state(), next.state());
            view = next;
            var preparing = preparingCold;
            if (preparing != null && next.state().coldUse().accepted(preparing)) completeCold(preparing);
            var source = preparingSource;
            if (source != null && (next.state().transfer().filter(value -> value.request().equals(source)).isPresent()
                    || next.state().transferOutcome(source).isPresent())) completeSource(source);
            // A direct acknowledgement can precede the queued directory message.
            // Wake after the new view is visible, retaining the removed incoming edge.
            bindings.wakeDeadEquipmentBodies(before,after);
            bindings.equipmentCapacityChanged(prior, next.state());
            if (prior != null) prior.reservation().map(value -> value.operation().producer()).ifPresent(bindings::economicClientReady);
            next.state().reservation().map(value -> value.operation().producer()).ifPresent(bindings::economicClientReady);
            listeners.values().forEach(Runnable::run);
        }
    }
    static final class CombatHandle {
        final CanonicalOwnerId owner;
        final ActorRef<PersistentCombat.Command> actor;
        private volatile PersistentCombat.Projection view;
        private volatile boolean failed;
        CombatHandle(CanonicalOwnerId owner, ActorRef<PersistentCombat.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<OwnedCombatState> state() { return Optional.ofNullable(view).map(PersistentCombat.Projection::state); }
        boolean failed() { return failed; }
        synchronized void published(PersistentCombat.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign combat publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.equals(next)) { failed = true; throw new IllegalStateException("conflicting combat publications"); }
            view = next;
        }
    }
    static final class EncounterHandle {
        final CanonicalOwnerId owner;
        final ActorRef<PersistentEncounter.Command> actor;
        private volatile PersistentEncounter.Projection view;
        private volatile boolean failed;
        EncounterHandle(CanonicalOwnerId owner, ActorRef<PersistentEncounter.Command> actor) { this.owner = owner; this.actor = actor; }
        Optional<PersistentEncounter.Projection> view() { return Optional.ofNullable(view); }
        boolean failed() { return failed; }
        synchronized void published(PersistentEncounter.Projection next) {
            if (!next.state().owner().equals(owner) || next.sequence() != next.state().revision()) throw new IllegalArgumentException("foreign encounter publication");
            if (view != null && next.sequence() < view.sequence()) return;
            if (view != null && next.sequence() == view.sequence() && !view.state().equals(next.state())) {
                failed = true; throw new IllegalStateException("conflicting encounter owner state");
            }
            view = next;
        }
    }
    static final class ResourceHandle {
        final ResourceStockGenesis seed;
        final CanonicalOwnerId owner;
        final ActorRef<PersistentResourceStock.Command> actor;
        final Map<SubjectId,ResourceStockGenesis.Source> sources;
        final List<ContainerRecord> containers, activeContainers;
        private volatile PersistentResourceStock.Projection view;
        private final Map<SubjectId, ResourceStockColdChange> coldPreparing = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<SubjectId, ResourceStockSourceTransfer> sourcePreparing = new java.util.concurrent.ConcurrentHashMap<>();
        synchronized void prepareSourceTransfer(ResourceStockSourceTransfer request) {
            if(!request.target().equals(owner))throw new IllegalArgumentException("native source preparation has another stock owner");
            var prior=sourcePreparing.putIfAbsent(request.actorId(),request);
            if(prior!=null && !prior.equals(request))throw new IllegalStateException("actor already prepares another native source transfer");
        }
        void completeSourceTransfer(ResourceStockSourceTransfer request) { sourcePreparing.remove(request.actorId(),request); }
        synchronized void prepareCold(ResourceStockColdChange request) {
            if (!request.target().equals(owner)) throw new IllegalArgumentException("COLD body preparation has another stock owner");
            if (coldPreparing.values().stream().anyMatch(prior -> !prior.equals(request) && !Collections.disjoint(prior.actors(), request.actors())))
                throw new IllegalStateException("one of the physical participants already has another COLD resource preparation");
            var prior = coldPreparing.putIfAbsent(request.actor().id(), request);
            if (prior != null && !prior.equals(request)) throw new IllegalStateException("body already has another COLD resource preparation");
        }
        void completeCold(ResourceStockColdChange request) { coldPreparing.remove(request.actor().id(), request); }
        private final Map<CanonicalOwnerId, ResourceStockColdChange> activityCold = new java.util.concurrent.ConcurrentHashMap<>();
        void activityCold(CanonicalOwnerId client, Optional<ResourceStockColdChange> request) {
            if (client.kind() != CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY && client.kind() != CanonicalOwnerId.Kind.CULTIVATION || !client.world().equals(owner.world()) || !client.subject().equals(owner.subject())
                    || request.filter(value -> !value.target().equals(owner) || !value.access().client().equals(client)).isPresent())
                throw new IllegalArgumentException("cold resource footprint has another declared client");
            if (request.isPresent()) activityCold.put(client, request.orElseThrow()); else activityCold.remove(client);
        }
        boolean preparingCold(SubjectId actor) {
            return sourcePreparing.containsKey(actor) || coldPreparing.values().stream().anyMatch(value -> value.actors().contains(actor)) || activityCold.values().stream().anyMatch(value -> value.actors().contains(actor));
        }

        private volatile boolean failed;
        ResourceHandle(ResourceStockGenesis seed,CanonicalOwnerId owner,ActorRef<PersistentResourceStock.Command> actor){
            this.seed=seed;this.owner=owner;this.actor=actor;
            sources=seed.sources().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(source->source.container().id(),source->source));
            // Input's defensive List.copyOf can retain these strict immutable lists by identity.
            containers=List.copyOf(sources.values().stream().map(ResourceStockGenesis.Source::container).toList());
            activeContainers=List.copyOf(sources.values().stream().filter(source->source.surface().status()==ContainerSurfaceStatus.ACTIVE)
                    .map(ResourceStockGenesis.Source::container).toList());
        }
        Optional<PersistentResourceStock.Indexed> read(){return Optional.ofNullable(view).map(PersistentResourceStock.Projection::read);}
        Optional<ResourceStockState> state(){return Optional.ofNullable(view).map(PersistentResourceStock.Projection::state);}
        boolean failed(){return failed;}
        private final Map<CanonicalOwnerId, Runnable> publicationListeners = new java.util.concurrent.ConcurrentHashMap<>();
        void onPublication(CanonicalOwnerId client, Runnable callback) {
            if (!client.world().equals(owner.world()) || publicationListeners.putIfAbsent(client, Objects.requireNonNull(callback)) != null)
                throw new IllegalArgumentException("duplicate or foreign stock publication subscription");
        }
        synchronized void published(PersistentResourceStock.Projection next){
            if(!next.state().owner().equals(owner) || next.sequence()!=next.state().revision())throw new IllegalArgumentException("foreign resource publication");
            if(view!=null && next.sequence()<view.sequence())return;
            if(view!=null && next.sequence()==view.sequence() && !next.state().equals(view.state())){failed=true;throw new IllegalStateException("conflicting resource publications");}
            boolean changed = view == null || next.sequence() > view.sequence();
            view=next;
            if (changed) publicationListeners.values().forEach(Runnable::run);
        }
    }
    /** One routing writer publishes immutable address maps; native consumers never create an actor. */
    static final class Bindings {
        private final java.util.concurrent.CompletableFuture<Void> catalogueReady = new java.util.concurrent.CompletableFuture<>();
        java.util.concurrent.CompletableFuture<Void> catalogueReady() { return catalogueReady; }
        private volatile Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> mobileActors = Map.of();
        private volatile Map<SubjectId, io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> mobileContainers = Map.of();
        Optional<io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> attachedStorage(SubjectId actor) { return Optional.ofNullable(mobileActors.get(actor)); }
        Optional<io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset> attachedContainer(SubjectId container) { return Optional.ofNullable(mobileContainers.get(container)); }
        private final io.farfrontier.palemirror.frontier.v3.api.WorldId world;
        private final java.util.function.Predicate<SubjectId> deadBody;
        Bindings(io.farfrontier.palemirror.frontier.v3.api.WorldId world){this(world,ignored->false);}
        Bindings(io.farfrontier.palemirror.frontier.v3.api.WorldId world,java.util.function.Predicate<SubjectId> deadBody) {
            this.world=Objects.requireNonNull(world);this.deadBody=Objects.requireNonNull(deadBody);
        }
        private void wakeDeadEquipmentBodies(Set<SubjectId> before,Set<SubjectId> after) {
            var affected=new HashSet<>(before);affected.addAll(after);
            for(var actor:affected)if(deadBody.test(actor))nativeBodyReady(actor);
        }
        io.farfrontier.palemirror.frontier.v3.api.WorldId world(){return world;}
        private volatile Map<SubjectId, Handle> homes = Map.of();
        private volatile Map<SubjectId, EconomyHandle> economies = Map.of();
        private volatile Map<SubjectId, ActivityHandle> activities = Map.of();
        private volatile Map<SubjectId, StationHandle> stations = Map.of();
        private volatile Map<SubjectId, LogisticsHandle> logistics = Map.of();
        Map<SubjectId, LogisticsHandle> logistics() { return logistics; }
        private volatile Map<SubjectId, TradeHandle> trades = Map.of();
        private volatile FinanceHandle finance;
        Map<SubjectId, TradeHandle> trades() { return trades; }
        private volatile Map<SubjectId, TransportHandle> transports = Map.of();
        Map<SubjectId, TransportHandle> transports() { return transports; }
        FinanceHandle finance() { return finance; }
        private volatile Map<SubjectId, BehaviourHandle> behaviours = Map.of();
        Map<SubjectId, BehaviourHandle> behaviours() { return behaviours; }
        private volatile Map<SubjectId, ClinicalHandle> clinicals = Map.of();
        Map<SubjectId, ClinicalHandle> clinicals() { return clinicals; }
        private volatile Map<SubjectId, SubjectId> residentHomes = Map.of();
        SubjectId residentHome(SubjectId actor) { return Objects.requireNonNull(residentHomes.get(actor), "undeclared resident home"); }
        private volatile Map<SubjectId, CultivationHandle> cultivations = Map.of();
        private volatile Map<SubjectId, ExtractionHandle> extractions = Map.of();
        private volatile Map<ExtractionGeometryIndex.Chunk, List<MiningColumn>> miningColumns = Map.of();
        private final java.util.concurrent.CompletableFuture<Void> minesRecovered = new java.util.concurrent.CompletableFuture<>();
        Map<SubjectId, ExtractionHandle> extractions() { return extractions; }
        Map<ExtractionGeometryIndex.Chunk, List<MiningColumn>> miningColumns() { return miningColumns; }
        java.util.concurrent.CompletableFuture<Void> minesRecovered() { return minesRecovered; }
        private volatile Map<SubjectId, ForestryHandle> forestries = Map.of();
        private volatile Map<ForestRegion, List<ForestryColumn>> forestColumns = Map.of();
        private final java.util.concurrent.CompletableFuture<Void> forestsRecovered = new java.util.concurrent.CompletableFuture<>();
        Map<SubjectId, ForestryHandle> forestries() { return forestries; }
        Map<ForestRegion, List<ForestryColumn>> forestColumns() { return forestColumns; }
        java.util.concurrent.CompletableFuture<Void> forestsRecovered() { return forestsRecovered; }
        private volatile LandHandle land;
        private volatile Map<SubjectId, ResourceFieldLayout> managedFields = Map.of();
        private volatile Map<ResourceFieldLayout.ChunkColumn, List<FrontierV3OwnedFieldSources.Declaration>> fieldColumns = Map.of();
        private final java.util.concurrent.CompletableFuture<Void> fieldsRecovered = new java.util.concurrent.CompletableFuture<>();
        Map<ResourceFieldLayout.ChunkColumn, List<FrontierV3OwnedFieldSources.Declaration>> fieldColumns() { return fieldColumns; }
        java.util.concurrent.CompletableFuture<Void> fieldsRecovered() { return fieldsRecovered; }
        Map<SubjectId, ResourceFieldLayout> managedFields() { return managedFields; }
        Map<SubjectId, CultivationHandle> cultivations() { return cultivations; }
        List<SourceProductionPursuit> sourcePursuits(SubjectId home, long tick) {
            var result = new ArrayList<SourceProductionPursuit>();
            var crop = cultivations.get(home); if (crop != null) { result.addAll(crop.sourcePursuits.get()); result.addAll(crop.sourceReviews.apply(tick)); }
            var forest = forestries.get(home); if (forest != null) result.addAll(forest.sourcePursuits.get());
            var mine = extractions.get(home); if (mine != null) { result.addAll(mine.sourcePursuits.get()); result.addAll(mine.sourceAdmissions.apply(tick)); }
            return result.stream().distinct().sorted(Comparator.comparing((SourceProductionPursuit value) -> value.source().id())
                    .thenComparing(SourceProductionPursuit::resultKey)).toList();
        }
        List<ProductionMaterialTransit> materialTransits(SubjectId home) {
            var result = new ArrayList<ProductionMaterialTransit>();
            var crop = cultivations.get(home);
            if (crop != null) crop.state().ifPresent(state -> state.jobs().values().stream()
                    .filter(job -> job.phase() == CultivationJob.Phase.TO_STORE || job.phase() == CultivationJob.Phase.DEPOSIT)
                    .forEach(job -> job.delivery().ifPresent(order -> result.add(new ProductionMaterialTransit(job.admission().successor(), order)))));
            var forest = forestries.get(home);
            if (forest != null) forest.state().ifPresent(state -> state.jobs().values().stream()
                    .filter(job -> job.phase() == ForestryJob.Phase.TO_STORE || job.phase() == ForestryJob.Phase.DEPOSIT)
                    .forEach(job -> job.delivery().ifPresent(order -> result.add(new ProductionMaterialTransit(job.admission().successor(), order)))));
            var mine = extractions.get(home);
            if (mine != null) mine.state().ifPresent(state -> state.jobs().values().stream()
                    .filter(job -> job.phase() == MiningJob.Phase.TO_STORE || job.phase() == MiningJob.Phase.DEPOSIT)
                    .forEach(job -> job.delivery().ifPresent(order -> result.add(new ProductionMaterialTransit(job.admission().successor(), order)))));
            var courier = logistics.get(home);
            if (courier != null) courier.state().ifPresent(state -> state.jobs().values().stream()
                    .filter(job -> job.phase() == LogisticsJob.Phase.TO_SOURCE || job.phase() == LogisticsJob.Phase.TAKE
                            || job.phase() == LogisticsJob.Phase.TO_DESTINATION || job.phase() == LogisticsJob.Phase.PLACE)
                    .filter(job -> job.cargo() instanceof LogisticsJob.Materials).forEach(job -> result.add(new ProductionMaterialTransit(
                            job.admission().successor(), ((LogisticsJob.Materials) job.cargo()).trip().place()))));
            return result.stream().filter(transit -> !deadBody.test(transit.execution().actorId())).distinct()
                    .sorted(Comparator.comparing(ProductionMaterialTransit::continuationKey)).toList();
        }
        Map<Region, SurveyedTerrain> landSurveys() {
            return land().flatMap(LandHandle::state).map(LandUseOwnerState::surveys).orElse(Map.of());
        }
        Optional<LandHandle> land() { return Optional.ofNullable(land); }
        private final Map<SubjectId,EquipmentHandle> equipment=new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<SubjectId,EquipmentContainerMove.Storage> equipmentStorages=new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<SubjectId,EquipmentContainerMove.Source> equipmentSources=new java.util.concurrent.ConcurrentHashMap<>();
        Map<SubjectId,EquipmentContainerMove.Source> equipmentSources(){return Collections.unmodifiableMap(equipmentSources);}
        void provider(EquipmentContainerMove.Source source) {
            equipmentSources.put(source.container().id(),source);
            if(source instanceof EquipmentContainerMove.Storage warehouse)equipmentStorages.put(warehouse.container().id(),warehouse);
        }
        Map<SubjectId,EquipmentContainerMove.Storage> equipmentStorages(){return equipmentStorages;}
        private volatile Map<SubjectId,ResourceHandle> resources=Map.of();
        private Map<SubjectId,List<ResourceHandle>> containerStocks=Map.of();
        List<ResourceHandle> containerStocks(SubjectId container){return containerStocks.getOrDefault(container,List.of());}
        private volatile Map<SubjectId,Optional<ResourceHandle>> residentStockInputs=Map.of();
        private final Map<SubjectId,List<ResourceHandle>> actorStocks=new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<SubjectId,List<EquipmentHandle>> homeEquipment = new java.util.concurrent.ConcurrentHashMap<>();
        List<EquipmentHandle> homeEquipment(SubjectId home) { return homeEquipment.getOrDefault(home, List.of()); }
        private final Map<SubjectId,List<EquipmentHandle>> actorEquipment=new java.util.concurrent.ConcurrentHashMap<>();
        List<EquipmentHandle> actorEquipment(SubjectId actor){return actorEquipment.getOrDefault(actor,List.of());}
        private final Map<SubjectId,List<EquipmentHandle>> containerEquipment = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<CanonicalOwnerId, java.util.function.Consumer<SubjectId>> equipmentContainerListeners = new java.util.concurrent.ConcurrentHashMap<>();
        void onEquipmentContainerChange(CanonicalOwnerId client, java.util.function.Consumer<SubjectId> callback) {
            if (!client.world().equals(world) || equipmentContainerListeners.putIfAbsent(client, Objects.requireNonNull(callback)) != null)
                throw new IllegalArgumentException("duplicate or foreign equipment container subscription");
        }
        private void equipmentCapacityChanged(ExactEquipmentState before, ExactEquipmentState after) {
            var old = before == null || before.retired() ? null : before.item().custody();
            var next = after.retired() ? null : after.item().custody();
            if (Objects.equals(old, next)) return;
            var containers = new HashSet<SubjectId>();
            if (old instanceof InventoryCustody.ContainerSlot slot) containers.add(slot.containerId());
            if (next instanceof InventoryCustody.ContainerSlot slot) containers.add(slot.containerId());
            equipmentContainerListeners.forEach((client, callback) -> {
                if (client.subject().equals(after.lastItem().economicOwnerId())) containers.forEach(callback);
            });
        }
        List<EquipmentHandle> containerEquipment(SubjectId container) { return containerEquipment.getOrDefault(container, List.of()); }
        private static Optional<SubjectId> itemContainer(ExactEquipmentState state) {
            return state != null && !state.retired() && state.item().custody() instanceof InventoryCustody.ContainerSlot slot ? Optional.of(slot.containerId()) : Optional.empty();
        }
        private void equipmentContainers(EquipmentHandle item, ExactEquipmentState before, ExactEquipmentState after) {
            var old = itemContainer(before); var next = itemContainer(after);
            old.filter(id -> !next.equals(Optional.of(id))).ifPresent(id -> containerEquipment.computeIfPresent(id, (ignored, current) -> {
                var remaining = current.stream().filter(value -> value != item).toList(); return remaining.isEmpty() ? null : remaining;
            }));
            next.filter(id -> !old.equals(Optional.of(id))).ifPresent(id -> containerEquipment.compute(id, (ignored, current) -> {
                var added = new ArrayList<>(current == null ? List.of() : current); added.add(item); return List.copyOf(added);
            }));
        }
        private static Set<SubjectId> equipmentActors(ExactEquipmentState state) {
            if(state.retired())return Set.of();
            var actors=new HashSet<SubjectId>();state.reservation().ifPresent(reserve->actors.add(reserve.activity().target().subject()));
            if(state.item().custody() instanceof InventoryCustody.Actor actor)actors.add(actor.actorId());
            state.death().pending().ifPresent(death->actors.add(death.request().death().body().actorId()));return Set.copyOf(actors);
        }
        private void equipmentActors(EquipmentHandle item,Set<SubjectId> before,Set<SubjectId> after) {
            for(var actor:before)if(!after.contains(actor))actorEquipment.computeIfPresent(actor,(ignored,current)-> {
                var next=current.stream().filter(value->value!=item).toList();return next.isEmpty()?null:next;
            });
            for(var actor:after)if(!before.contains(actor))actorEquipment.compute(actor,(ignored,current)-> {
                var next=new ArrayList<>(current==null?List.of():current);next.add(item);return List.copyOf(next);
            });
        }
        private volatile Map<SubjectId, CombatHandle> combat = Map.of();
        private volatile Map<SubjectId, EncounterHandle> encounters = Map.of();
        private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> responseReady = new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final Set<SubjectId> responseQueued = java.util.concurrent.ConcurrentHashMap.newKeySet();
        private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> nativeMenuMoveReady=new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final Set<SubjectId> nativeMenuMoveQueued=java.util.concurrent.ConcurrentHashMap.newKeySet();
        void nativeMenuMoveReady(SubjectId item){if(nativeMenuMoveQueued.add(item))nativeMenuMoveReady.offer(item);}
        SubjectId pollNativeMenuMoveReady(){var item=nativeMenuMoveReady.poll();if(item!=null)nativeMenuMoveQueued.remove(item);return item;}
        private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> nativeBodyReady=new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final Set<SubjectId> nativeBodyQueued=java.util.concurrent.ConcurrentHashMap.newKeySet();
        private final Set<SubjectId> miningSupportWaiters = java.util.concurrent.ConcurrentHashMap.newKeySet();
        void awaitMiningSupport(SubjectId actor) { miningSupportWaiters.add(actor); }
        void miningSupportChanged() {
            for (var actor : List.copyOf(miningSupportWaiters)) if (miningSupportWaiters.remove(actor)) nativeBodyReady(actor);
        }
        void nativeBodyReady(SubjectId actor){if(nativeBodyQueued.add(actor))nativeBodyReady.offer(actor);}
        SubjectId pollNativeBodyReady(){var actor=nativeBodyReady.poll();if(actor!=null)nativeBodyQueued.remove(actor);return actor;}
        /** Derived readiness only: each domain retains its own jobs. Removals
         * matter too, because a body may still be pursuing the former goal. */
        <T> void nativeBodyChanges(Map<SubjectId, T> before, Map<SubjectId, T> after) {
            nativeBodyChanges(before, after, Objects::equals);
        }
        <T> void nativeBodyChanges(Map<SubjectId, T> before, Map<SubjectId, T> after,
                java.util.function.BiPredicate<T, T> sameIntent) {
            before.forEach((actor, prior) -> {
                var next = after.get(actor);
                if (next == null || !sameIntent.test(prior, next)) nativeBodyReady(actor);
            });
            after.keySet().stream().filter(actor -> !before.containsKey(actor)).forEach(this::nativeBodyReady);
        }
        <T> void nativeBodyChange(Optional<T> before, Optional<T> after,
                java.util.function.Function<T, ? extends Collection<SubjectId>> participants) {
            if (before.equals(after)) return;
            before.ifPresent(value -> participants.apply(value).forEach(this::nativeBodyReady));
            after.ifPresent(value -> participants.apply(value).forEach(this::nativeBodyReady));
        }
        private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> nativeTossReady=new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final Set<SubjectId> nativeTossQueued=java.util.concurrent.ConcurrentHashMap.newKeySet();
        void nativeTossReady(SubjectId item){if(nativeTossQueued.add(item))nativeTossReady.offer(item);}
        SubjectId pollNativeTossReady(){var item=nativeTossReady.poll();if(item!=null)nativeTossQueued.remove(item);return item;}
        private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> nativeLossReady=new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final Set<SubjectId> nativeLossQueued=java.util.concurrent.ConcurrentHashMap.newKeySet();
        void nativeLossReady(SubjectId item){if(nativeLossQueued.add(item))nativeLossReady.offer(item);}
        SubjectId pollNativeLossReady(){var item=nativeLossReady.poll();if(item!=null)nativeLossQueued.remove(item);return item;}
        private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> nativeExactReady=new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final Set<SubjectId> nativeExactQueued=java.util.concurrent.ConcurrentHashMap.newKeySet();
        void nativeExactReady(SubjectId owner){if(nativeExactQueued.add(owner))nativeExactReady.offer(owner);}
        SubjectId pollNativeExactReady(){var owner=nativeExactReady.poll();if(owner!=null)nativeExactQueued.remove(owner);return owner;}
        private final java.util.concurrent.ConcurrentLinkedQueue<SubjectId> nativeStockReady=new java.util.concurrent.ConcurrentLinkedQueue<>();
        private final Set<SubjectId> nativeStockQueued=java.util.concurrent.ConcurrentHashMap.newKeySet();
        void nativeStockReady(SubjectId owner){if(nativeStockQueued.add(owner))nativeStockReady.offer(owner);}
        SubjectId pollNativeStockReady(){var owner=nativeStockReady.poll();if(owner!=null)nativeStockQueued.remove(owner);return owner;}
        // Published results and admitted activity continuations share a bounded
        // lane. Only an already prepared offer may reach admission here; no background exploration.
        private final FrontierV3ReadySignalQueue<CanonicalOwnerId> economicCompleted = new FrontierV3ReadySignalQueue<>(System::nanoTime);
        void economicCompletionReady(CanonicalOwnerId owner) { economicCompleted.offer(owner); }
        int economicCompletionCount() { return economicCompleted.pending(); }
        FrontierV3ReadySignalQueue.Signal<CanonicalOwnerId> routeEconomicCompletion() { return economicCompleted.route(); }
        CanonicalOwnerId beginEconomicCompletion(FrontierV3ReadySignalQueue.Signal<CanonicalOwnerId> entry) {
            var owner = economicCompleted.begin(entry);
            long now = System.nanoTime(); long waited = Math.max(0L, now - entry.enqueuedNanos());
            if (!diagnosticHomes.isEmpty()) completionPressure.taken(diagnosticHome(owner), entry.enqueuedNanos(), now);
            var prior = completedTimings.getOrDefault(owner.kind(), new CompletionTiming(0, 0, 0));
            completedTimings.put(owner.kind(), new CompletionTiming(prior.taken() + 1, prior.totalNanos() + waited, Math.max(prior.maxNanos(), waited)));
            return owner;
        }
        CanonicalOwnerId pollEconomicCompletion() {
            var entry = routeEconomicCompletion(); return entry == null ? null : beginEconomicCompletion(entry);
        }
        private record CompletionTiming(long taken, long totalNanos, long maxNanos) { }
        private final Map<CanonicalOwnerId.Kind, CompletionTiming> completedTimings = new EnumMap<>(CanonicalOwnerId.Kind.class);
        private final FrontierV3ReadySignalQueue<CanonicalOwnerId> economyReady = new FrontierV3ReadySignalQueue<>(System::nanoTime);
        private long economicReadyTaken, economicReadyWaitNanos, economicReadyMaxWaitNanos;
        private volatile Map<CanonicalOwnerId, SubjectId> diagnosticHomes = Map.of();
        private final FrontierV3ReadyPressureDiagnostic ordinaryPressure = new FrontierV3ReadyPressureDiagnostic();
        private final FrontierV3ReadyPressureDiagnostic completionPressure = new FrontierV3ReadyPressureDiagnostic();
        void registerEconomicDiagnosticHomes(Map<CanonicalOwnerId, SubjectId> homes) { diagnosticHomes = Map.copyOf(homes); }
        String diagnosticHome(CanonicalOwnerId owner) {
            var home = diagnosticHomes.get(owner);
            return home == null ? "unattributed" : home.value();
        }
        private String diagnosticReadyKey(FrontierV3ReadySignalQueue.Signal<CanonicalOwnerId> entry) {
            return entry.key().kind().name() + "/" + entry.key().subject().value();
        }
        private volatile Set<CanonicalOwnerId> economicAdapters = Set.of();
        private volatile Set<CanonicalOwnerId> currentActivityAdapters = Set.of();
        void registerEconomicAdapters(Set<CanonicalOwnerId> owners) { economicAdapters = Set.copyOf(owners); }
        void registerCurrentActivityAdapters(Set<CanonicalOwnerId> owners) { currentActivityAdapters = Set.copyOf(owners); }
        void economicClientReady(CanonicalOwnerId owner) {
            if (economicAdapters.contains(owner)) economyReady(owner);
            if (currentActivityAdapters.contains(owner)) economicCompletionReady(owner);
        }
        void staffingReady(SubjectId home) {
            var economy = economies.get(home);
            if (economy != null) economicClientReady(economy.owner);
        }
        void signalEconomicReady(CanonicalOwnerId owner, Runnable signal) { economyReady(owner); signal.run(); }
        Runnable economicContinuation(CanonicalOwnerId owner, Runnable signal) {
            Objects.requireNonNull(owner); Objects.requireNonNull(signal);
            return () -> signalEconomicReady(owner, signal);
        }
        /** Readiness addresses the already declared owner, never a domain selected from an ID. */
        void economyReady(CanonicalOwnerId owner) { economyReady.offer(owner); }
        int economyReadyCount() { return economyReady.pending(); }
        FrontierV3ReadySignalQueue.Signal<CanonicalOwnerId> routeEconomyReady() { return economyReady.route(); }
        CanonicalOwnerId beginEconomyReady(FrontierV3ReadySignalQueue.Signal<CanonicalOwnerId> entry) {
            var owner = economyReady.begin(entry);
            long now = System.nanoTime(); long waited = Math.max(0L, now - entry.enqueuedNanos());
            if (!diagnosticHomes.isEmpty()) ordinaryPressure.taken(diagnosticHome(owner), entry.enqueuedNanos(), now);
            economicReadyTaken++; economicReadyWaitNanos += waited; economicReadyMaxWaitNanos = Math.max(economicReadyMaxWaitNanos, waited);
            return owner;
        }
        CanonicalOwnerId pollEconomyReady() {
            var entry = routeEconomyReady(); return entry == null ? null : beginEconomyReady(entry);
        }
        /** Passive host queue timing; never a canonical due time or admission rule. */
        Map<String, Object> economicReadyDiagnostic() {
            long now = System.nanoTime();
            var completed = new TreeMap<String, Object>();
            completedTimings.forEach((kind, value) -> completed.put(kind.name(), Map.of("taken", value.taken(),
                    "meanWaitMillis", value.totalNanos() / value.taken() / 1_000_000L, "maxWaitMillis", value.maxNanos() / 1_000_000L)));
            var result = new TreeMap<String, Object>(Map.of("completionQueued", economicCompleted.pending(), "completedByOwnerKind", completed,
                    "queued", economyReady.pending(), "taken", economicReadyTaken,
                    "oldestWaitMillis", economyReady.oldest(now) / 1_000_000L,
                    "meanWaitMillis", economicReadyTaken == 0 ? 0L : economicReadyWaitNanos / economicReadyTaken / 1_000_000L,
                    "maxWaitMillis", economicReadyMaxWaitNanos / 1_000_000L));
            if (!diagnosticHomes.isEmpty()) {
                result.put("ordinaryByHome", ordinaryPressure.snapshot(economyReady.outstanding(),
                        entry -> diagnosticHome(entry.key()), this::diagnosticReadyKey, FrontierV3ReadySignalQueue.Signal::enqueuedNanos, now));
                result.put("completionByHome", completionPressure.snapshot(economicCompleted.outstanding(),
                        entry -> diagnosticHome(entry.key()), this::diagnosticReadyKey, FrontierV3ReadySignalQueue.Signal::enqueuedNanos, now));
                result.put("readyByHomeConsistency", "CONCURRENT_QUEUE_SNAPSHOT");
            }
            return Map.copyOf(result);
        }
        void responseReady(SubjectId home) { if (responseQueued.add(home)) responseReady.offer(home); }
        SubjectId pollResponseReady() {
            var home = responseReady.poll(); if (home != null) responseQueued.remove(home); return home;
        }
        Map<SubjectId, Handle> homes() { return homes; }
        Map<SubjectId, EconomyHandle> economies() { return economies; }
        Map<SubjectId, ActivityHandle> activities() { return activities; }
        Map<SubjectId, StationHandle> stations() { return stations; }
        private volatile Map<SubjectId, List<StationHandle>> stationsByHome = Map.of();
        List<StationHandle> homeStations(SubjectId home) { return stationsByHome.getOrDefault(home, List.of()); }
        boolean stationAdopted(UUID intent, StationStockNative effect) {
            var station = stations.get(effect.use().producer().subject());
            return station != null && station.owner.equals(effect.use().producer()) && !station.failed()
                    && station.state().filter(value -> value.adopted(intent, effect.use())).isPresent();
        }
        Map<SubjectId, EquipmentHandle> equipment() { return Collections.unmodifiableMap(equipment); }
        Map<SubjectId,ResourceHandle> resources(){return resources;}
        boolean stockInputsReady(SubjectId actor) {
            var input=residentStockInputs.get(actor);
            return input!=null && input.map(handle -> {
                var activity = activities.get(handle.owner.subject());
                // Recovered household COLD requests publish their body pin before
                // native admission can observe an otherwise idle stock snapshot.
                return !handle.failed() && handle.read().isPresent() && activity != null && !activity.failed() && activity.state().isPresent();
            }).orElse(true);
        }
        List<ResourceHandle> actorStocks(SubjectId actor){return actorStocks.getOrDefault(actor,List.of());}
        List<ResourceHandle> stockInputs(SubjectId actor) {
            var input=residentStockInputs.get(actor);
            if(input==null)throw new IllegalArgumentException("body resource inputs were not declared");
            var known=new LinkedHashSet<ResourceHandle>();input.ifPresent(known::add);known.addAll(actorStocks(actor));return List.copyOf(known);
        }
        private Set<SubjectId> stockActors(PersistentResourceStock.Indexed view) {
            var actors=new HashSet<>(view.actors().keySet());actors.addAll(view.busyActors());actors.addAll(view.state().cargo().carriers());
            view.accounts().stream().map(CustodyAccount::custody).filter(ResourceCustody.Container.class::isInstance).map(ResourceCustody.Container.class::cast)
                    .map(container -> mobileContainers.get(container.containerId())).filter(Objects::nonNull).forEach(asset -> actors.add(asset.actorId()));
            return Set.copyOf(actors);
        }
        private void stockActors(ResourceHandle handle,Set<SubjectId> before,Set<SubjectId> after) {
            for(var actor:before)if(!after.contains(actor))actorStocks.computeIfPresent(actor,(ignored,current)-> {
                var retained=current.stream().filter(value->value!=handle).toList();return retained.isEmpty()?null:retained;
            });
            for(var actor:after)if(!before.contains(actor))actorStocks.compute(actor,(ignored,current)-> {
                var retained=new ArrayList<>(current==null?List.of():current);retained.add(handle);return List.copyOf(retained);
            });
        }
        Map<SubjectId, CombatHandle> combat() { return combat; }
        Map<SubjectId, EncounterHandle> encounters() { return encounters; }
    }
    static Behavior<Command> create(WorldRegistration registration, FrontierBootstrap bootstrap,
            Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, List<ExactEquipmentGenesis> equipment, List<ResourceStockGenesis> stock,
            EconomicLedger initialFinance, Map<SubjectId, ResidentNutrition> initialNutrition, Rules rules, Runnable ready,
            ActorRef<FrontierV3ResidentOwners.Command> residentDirectory, java.nio.file.Path surveyDirectory) {
        return Behaviors.setup(context -> new Directory(context, registration, bootstrap, residents, equipment, stock, initialFinance, initialNutrition, rules, ready, residentDirectory, surveyDirectory));
    }
    private static final class Directory extends AbstractBehavior<Command> {
        private final UUID incarnation;
        private final Map<SubjectId, ResidentNutrition> initialNutrition;
        private final WorldRegistration registration;
        private final Map<String,ActorRef<PersistentExactEquipment.Command>> itemAddresses=new HashMap<>();
        private final Map<SubjectId,ExactEquipmentOwnerRecord.Initialized> itemDefinitions=new HashMap<>();
        private final Map<String,Set<ActorRef<CreationReceipt>>> birthReplies=new HashMap<>();
        private final Map<String,ExactEquipmentOwnerRecord.Initialized> birthRequests=new HashMap<>();
        private final Set<String> recoveringItems=new HashSet<>();
        private final Map<SubjectId,EquipmentContainerMove.Storage> declaredStorages=new LinkedHashMap<>();
        private boolean discoveryStarted,discoveryDone,pageInFlight,pageReceived,opened;
        private Optional<String> discoveryAfter=Optional.empty();
        private final FrontierBootstrap bootstrap;
        private final Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents;
        private final List<ExactEquipmentGenesis> equipment;
        private final List<ResourceStockGenesis> stock;
        private final Rules rules;
        private final Runnable ready;
        private final Map<SubjectId, Handle> homes = new LinkedHashMap<>();
        private final Map<SubjectId, EconomyHandle> economies = new LinkedHashMap<>();
        private final Map<SubjectId, ActivityHandle> activities = new LinkedHashMap<>();
        private final Map<SubjectId, StationHandle> stations = new LinkedHashMap<>();
        private final Map<SubjectId, LogisticsHandle> logistics = new LinkedHashMap<>();
        private final ActorRef<PersistentLogistics.Projection> logisticsPublications;
        private final Map<SubjectId, TradeHandle> trades = new LinkedHashMap<>();
        private final ActorRef<PersistentTrade.Projection> tradePublications;
        private final Map<SubjectId, TransportHandle> transports = new LinkedHashMap<>();
        private final ActorRef<PersistentTransport.Projection> transportPublications;
        private Map<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>> tradeStocks;
        private final FinanceHandle finance;
        private final Map<SubjectId, BehaviourHandle> behaviours = new LinkedHashMap<>();
        private final ActorRef<PersistentResidentBehaviour.Projection> behaviourPublications;
        private final Map<SubjectId, ClinicalHandle> clinicals = new LinkedHashMap<>();
        private final ActorRef<PersistentClinical.Projection> clinicalPublications;
        private final Map<SubjectId, CultivationHandle> cultivations = new LinkedHashMap<>();
        // Direct reply adoption may update a handle before its directory message.
        // Compare against delivered notifications, not that already updated projection.
        private final Map<SubjectId, Optional<SettlementProductionPlan>> notifiedStockPlans = new HashMap<>();
        private final Map<SubjectId, SettlementEconomyState> notifiedEconomies = new HashMap<>();
        private final Map<SubjectId, ProductionStationOwnerState> notifiedStations = new HashMap<>();
        private final Map<SubjectId, AcknowledgedPublicationQueue<PeerKey, PersistentSettlementSecurity.Command>> securityPeerDelivery = new HashMap<>();
        private final Map<SubjectId, Map<SubjectId, LogisticsJob>> notifiedCouriers = new HashMap<>();
        private final Map<SubjectId, TransportJob> notifiedMissions = new HashMap<>();
        private final Map<SubjectId, Map<SubjectId, CultivationJob>> notifiedFarmers = new HashMap<>();
        private final Map<SubjectId, Map<SubjectId, SettlementActivityState.Person>> notifiedHouseholds = new HashMap<>();
        private final Map<SubjectId, Map<SubjectId, ResourceFieldLayout>> homeManagedFields = new HashMap<>();
        private final ActorRef<PersistentCultivation.Projection> cultivationPublications;
        private final Map<SubjectId, ExtractionHandle> extractions = new LinkedHashMap<>();
        private final Map<SubjectId, Map<SubjectId, ExtractionOwnerState.Source>> indexedMiningSources = new HashMap<>();
        private final Map<SubjectId, Map<SubjectId, ExtractionLayout>> indexedMiningLayouts = new HashMap<>();
        private final ActorRef<PersistentExtraction.Projection> extractionPublications;
        private final Map<SubjectId, ForestryHandle> forestries = new LinkedHashMap<>();
        private final ActorRef<PersistentForestry.Projection> forestryPublications;
        private final Map<SubjectId, Integer> indexedForestCounts = new HashMap<>();
        private final LandHandle land;
        private final Map<SubjectId, List<StationHandle>> homeStations = new HashMap<>();
        private final Map<SubjectId, EquipmentHandle> items = new LinkedHashMap<>();
        private final Map<SubjectId,Map<CanonicalOwnerId,EquipmentHandle>> homeItems=new HashMap<>();
        private final Set<SubjectId> homeIds;
        private final Map<SubjectId,ResourceHandle> resources=new LinkedHashMap<>();
        private final Map<SubjectId, CombatHandle> fights = new LinkedHashMap<>();
        private final Map<SubjectId, EncounterHandle> encounters = new LinkedHashMap<>();
        private final Map<SubjectId, SubjectId> fightHomes = new LinkedHashMap<>();
        private final Bindings bindings;
        private final ActorRef<PersistentSettlementSecurity.Projection> publications;
        private final ActorRef<PersistentSettlementEconomy.Projection> economyPublications;
        private final ActorRef<PersistentSettlementActivity.Projection> activityPublications;
        private final ActorRef<PersistentProductionStation.Projection> stationPublications;
        private final ActorRef<PersistentResidentAuthority.Projection> residentPublications;
        private final ActorRef<FrontierV3ResidentOwners.Command> residentDirectory;
        private final ActorRef<PersistentExactEquipment.Publication> equipmentPublications;
        private final ActorRef<PersistentResourceStock.Projection> resourcePublications;
        private final ActorRef<PersistentCombat.Projection> combatPublications;
        private final ActorRef<PersistentEncounter.Projection> encounterPublications;
        private ActorRef<Bindings> reply;
        private int offset;
        Directory(ActorContext<Command> context, WorldRegistration registration, FrontierBootstrap bootstrap,
                Map<SubjectId, FrontierV3ResidentOwners.ResidentHandle> residents, List<ExactEquipmentGenesis> equipment, List<ResourceStockGenesis> stock,
            EconomicLedger initialFinance, Map<SubjectId, ResidentNutrition> initialNutrition, Rules rules, Runnable ready,
            ActorRef<FrontierV3ResidentOwners.Command> residentDirectory, java.nio.file.Path surveyDirectory) {
            super(context); this.initialNutrition = Map.copyOf(initialNutrition); this.registration=Objects.requireNonNull(registration);this.incarnation=registration.incarnation();
            if(!registration.owner().world().equals(bootstrap.worldId()))throw new IllegalArgumentException("resource directory belongs to another registered world");
            this.bootstrap = bootstrap; this.residents = Map.copyOf(residents);
            var residentViews=this.residents;
            this.bindings=new Bindings(bootstrap.worldId(),actor->Optional.ofNullable(residentViews.get(actor))
                    .flatMap(FrontierV3ResidentOwners.ResidentHandle::authorityView).flatMap(view->view.state().death()).isPresent());
            this.equipment = List.copyOf(equipment); this.rules = rules; this.ready = ready;
            this.stock=List.copyOf(stock);
            for(var seed:equipment)declareStorage(declaredStorages,new EquipmentContainerMove.Storage(seed.container(),seed.surface(),seed.custody(),EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS));
            for(var seed:stock)for(var source:seed.sources())if(source.surface().status()==ContainerSurfaceStatus.ACTIVE && source.container().storage().isPresent())
                declareStorage(declaredStorages,new EquipmentContainerMove.Storage(source.container(),source.surface(),source.custody(),EquipmentContainerMove.CapacityAuthority.INDEPENDENT_RESOURCE_OWNERS));
            bindings.equipmentStorages.putAll(declaredStorages);bindings.equipmentSources.putAll(declaredStorages);
            var homes=bootstrap.settlements().stream().map(Settlement::id).collect(java.util.stream.Collectors.toUnmodifiableSet());homeIds=homes;
            if(stock.size()>homes.size() || stock.stream().map(ResourceStockGenesis::settlement).distinct().count()!=stock.size()
                    || stock.stream().anyMatch(seed->!homes.contains(seed.settlement())))throw new IllegalArgumentException("resource input has duplicate or foreign settlement owners");
            if (equipment.size() > bootstrap.residentCount() || equipment.stream().map(seed -> seed.item().id()).distinct().count() != equipment.size())
                throw new IllegalArgumentException("bounded equipment genesis has duplicate items");
            publications = context.messageAdapter(PersistentSettlementSecurity.Projection.class, Published::new);
            stationPublications = context.messageAdapter(PersistentProductionStation.Projection.class, StationPublished::new);
            tradePublications = context.messageAdapter(PersistentTrade.Projection.class, TradePublished::new);
            transportPublications = context.messageAdapter(PersistentTransport.Projection.class, TransportPublished::new);
            var financeOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.FINANCE, new SubjectId("world:finance"));
            var money = context.spawn(PersistentFinance.create(incarnation, new FinanceOwnerState(financeOwner, 0, initialFinance, Map.of()),
                    context.messageAdapter(PersistentFinance.Projection.class, FinancePublished::new)), "finance");
            finance = new FinanceHandle(financeOwner, money); bindings.finance = finance; getContext().watchWith(money, new Stopped(financeOwner));
            logisticsPublications = context.messageAdapter(PersistentLogistics.Projection.class, LogisticsPublished::new);
            behaviourPublications = context.messageAdapter(PersistentResidentBehaviour.Projection.class, BehaviourPublished::new);
            clinicalPublications = context.messageAdapter(PersistentClinical.Projection.class, ClinicalPublished::new);
            cultivationPublications = context.messageAdapter(PersistentCultivation.Projection.class, CultivationPublished::new);
            extractionPublications = context.messageAdapter(PersistentExtraction.Projection.class, ExtractionPublished::new);
            forestryPublications = context.messageAdapter(PersistentForestry.Projection.class, ForestryPublished::new);
            if (bootstrap.ruleset().genesis().worksites() == io.farfrontier.palemirror.frontier.v3.worldgen.WorldGenesisSpec.Worksites.ECONOMIC_DEVELOPMENT
                    && bootstrap.ruleset().fields().cultivation().isPresent()) {
                var owner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LAND_USE, new SubjectId("world:land"));
                var rights = io.farfrontier.palemirror.frontier.v3.model.land.InitialSiteUsePlan.initial(bootstrap, new ResourceSiteState(Map.of(), Map.of(), Map.of()),
                        io.farfrontier.palemirror.frontier.v3.model.extraction.ExtractionSiteState.empty());
                var actor = context.spawn(PersistentLandUse.create(incarnation, new LandUseOwnerState(owner, rights), bootstrap,
                        new io.farfrontier.palemirror.frontier.v3.persistence.LandSurveyArchive(surveyDirectory),
                        context.messageAdapter(PersistentLandUse.Projection.class, LandPublished::new)), "land-use");
                land = new LandHandle(owner, actor); getContext().watchWith(actor, new Stopped(owner)); bindings.land = land;
            } else land = null;
            activityPublications = context.messageAdapter(PersistentSettlementActivity.Projection.class, ActivityPublished::new);
            economyPublications = context.messageAdapter(PersistentSettlementEconomy.Projection.class, EconomyPublished::new);
            residentPublications = context.messageAdapter(PersistentResidentAuthority.Projection.class, ResidentPublished::new);
            this.residentDirectory = Objects.requireNonNull(residentDirectory);
            equipmentPublications = context.messageAdapter(PersistentExactEquipment.Publication.class, EquipmentPublished::new);
            resourcePublications=context.messageAdapter(PersistentResourceStock.Projection.class,ResourcePublished::new);
            combatPublications = context.messageAdapter(PersistentCombat.Projection.class, CombatPublished::new);
            encounterPublications = context.messageAdapter(PersistentEncounter.Projection.class, EncounterPublished::new);
        }
        private static void declareStorage(Map<SubjectId,EquipmentContainerMove.Storage> declarations,EquipmentContainerMove.Storage value) {
            var old=declarations.putIfAbsent(value.container().id(),value);
            if(old!=null && !old.equals(value))throw new IllegalArgumentException("competing immutable exact storage declarations");
        }
        private static void financePublished(FinanceHandle finance, Map<SubjectId, EconomyHandle> economies, Map<SubjectId, TradeHandle> trades, Bindings bindings, Runnable ready, PersistentFinance.Projection projection) {
                var before = finance.state();
                finance.published(projection);
                if (before.isPresent() && finance.state().orElseThrow() == projection.state()) {
                    var affected = new HashSet<SubjectId>();
                    projection.state().receipts().forEach((owner, receipt) -> {
                        if (!before.get().accepted(receipt)) {
                            affected.add(receipt.reservation().payerId());
                            affected.add(receipt.reservation().payeeId());
                        }
                    });
                    for (var id : affected) {
                        var economy = economies.get(id);
                        var trade = trades.get(id);
                        if (economy != null) bindings.economicClientReady(economy.owner);
                        if (trade != null) bindings.economicClientReady(trade.owner);
                    }
                }
                ready.run();
        }
        private static void tradePublished(Map<SubjectId, TradeHandle> trades, Map<SubjectId, EconomyHandle> economies, Bindings bindings, Runnable ready, PersistentTrade.Projection projection) {
                var home = projection.state().owner().subject(); var handle = trades.get(home);
                var priorJob = handle.state().flatMap(TradeOwnerState::job);
                var priorGroup = handle.state().flatMap(TradeOwnerState::group).map(GroupTradeJob::proposal).flatMap(TransportJob::consumption);
                handle.published(projection);
                var groupConsumption = handle.state().flatMap(TradeOwnerState::group).map(GroupTradeJob::proposal).flatMap(TransportJob::consumption);
                if (!priorGroup.equals(groupConsumption)) java.util.stream.Stream.concat(priorGroup.stream(), groupConsumption.stream())
                        .map(value -> value.consumer().subject()).distinct().forEach(dispatcher -> bindings.economicClientReady(economies.get(dispatcher).owner));
                bindings.nativeBodyChange(priorJob, handle.state().orElseThrow().job(), job -> List.of(job.actor()));
                bindings.economicClientReady(projection.state().owner()); ready.run();
        }
        @Override public Receive<Command> createReceive() {
            return newReceiveBuilder().onMessage(Stop.class, ignored -> stopOwners()).onMessage(Open.class, message -> {
                if (reply != null) throw new IllegalStateException("security directory opened twice");
                reply = message.reply(); reply.tell(bindings);
                getContext().getSelf().tell(new Continue()); return this;
            }).onMessage(Continue.class, ignored -> {
                continueOpen();return this;
            }).onMessage(AdmitEquipment.class,message->{
                admitEquipment(message);return this;
            }).onMessage(EquipmentPage.class,message->{
                if(!pageInFlight || message.failure()!=null)throw new IllegalStateException("equipment journal discovery failed",message.failure());
                pageInFlight=false;pageReceived=true;
                if(message.addresses().size()>64)throw new IllegalStateException("equipment journal discovery exceeded its bounded page");
                for(var address:message.addresses()) {
                    if(!address.world().equals(registration) || discoveryAfter.filter(previous->previous.compareTo(address.persistenceId())>=0).isPresent())
                        throw new IllegalStateException("equipment journal discovery crossed its world or pagination cursor");
                    discoveryAfter=Optional.of(address.persistenceId());
                    if(!itemAddresses.containsKey(address.persistenceId())) {
                        var actor=getContext().spawn(PersistentExactEquipment.recover(address,rules.equipment(),equipmentPublications),"stored-item-"+key(address.persistenceId()));
                        itemAddresses.put(address.persistenceId(),actor);recoveringItems.add(address.persistenceId());
                        getContext().watchWith(actor,new EquipmentStopped(address));
                    }
                }
                discoveryDone=message.addresses().size()<64;
                advanceDiscovery();return this;
            }).onMessage(EquipmentStopped.class,message->{
                throw new IllegalStateException("persistent equipment owner stopped: "+message.address().persistenceId());

            }).onMessage(PeerDeliveryDone.class, message -> {
                var delivery = securityPeerDelivery.get(message.home());
                boolean accepted = message.error() == null && message.read().accepted();
                if (delivery != null && delivery.complete(message.token(), accepted)) {
                    if (accepted) {
                        var handle = homes.get(message.home());
                        if (handle.peerRead == null || !handle.peerRead.lifetime().equals(message.read().lifetime())) delivery.replay();
                        handle.peerRead = message.read(); drainSecurityPeers(message.home());
                    } else getContext().scheduleOnce(java.time.Duration.ofMillis(100), getContext().getSelf(), new RetryPeerDelivery(message.home()));
                }
                return this;
            }).onMessage(RetryPeerDelivery.class, message -> { drainSecurityPeers(message.home()); return this;
            }).onMessage(Published.class, message -> {
                var publication = message.projection(); var handle = homes.get(publication.state().owner().subject());
                var priorMotion = handle.view().map(value -> FrontierV3ResidentBodyActivities.guardMotions(value.state())).orElse(Map.of());
                handle.published(publication);
                // Recovery publishes even without a business revision change.
                // Probe its lifetime so a restarted recipient gets the catalogue again.
                drainSecurityPeers(publication.state().owner().subject(), true);
                bindings.nativeBodyChanges(priorMotion, FrontierV3ResidentBodyActivities.guardMotions(handle.view().orElseThrow().state()));
                bindings.responseReady(publication.state().owner().subject());
                bindings.staffingReady(publication.state().owner().subject());
                wakeDeadBodies(publication.state().appointments().values().stream().map(appointment->appointment.duty().execution().actorId()).collect(java.util.stream.Collectors.toSet()));
                economies.get(publication.state().owner().subject()).actor.tell(new PersistentSettlementEconomy.SecurityChanged(publication.state()));
                encounters.get(publication.state().owner().subject()).actor.tell(new PersistentEncounter.HomeChanged(publication.state()));
                var personal = behaviours.get(publication.state().owner().subject());
                if (personal != null) publication.state().lastNative().ifPresent(nativeFact -> {
                    if (nativeFact.fact() instanceof io.farfrontier.palemirror.frontier.v3.model.security.SecurityEvent.Incident incident)
                        personal.actor.tell(new PersistentResidentBehaviour.Threatened(new ResidentBehaviourState.Threat(nativeFact.id(), publication.state().owner(), publication.sequence(),
                                incident.victim(), incident.attacker(), new SurfaceAnchor(incident.victimPosition()), incident.visibleAttackerPosition().map(SurfaceAnchor::new), nativeFact.tick(),
                                    Math.addExact(nativeFact.tick(), bootstrap.ruleset().evasion().quietTicks()))));
                });
                var home = homes.get(publication.state().owner().subject());
                economies.get(home.owner().subject()).state().ifPresent(value -> offerSecurityPeer(home.owner().subject(), new PersistentSettlementSecurity.EconomyChanged(
                        new PersistentSettlementEconomy.Projection(value.revision(), value))));
                for (var appointment : publication.state().appointments().values()) {
                    var duty = appointment.duty();
                    if (!fights.containsKey(duty.id())) spawnCombat(duty);
                }
                ready.run(); return this;
            }).onMessage(LandPublished.class, message -> {
                land.published(message.projection()); ready.run(); return this;
            }).onMessage(ForestryPublished.class, message -> {
                var handle = forestries.get(message.projection().state().owner().subject());
                var priorJobs = handle.state().map(ForestryOwnerState::jobs).orElse(Map.of());
                handle.published(message.projection());
                bindings.nativeBodyChanges(priorJobs, handle.state().orElseThrow().jobs());
                bindings.economyReady(handle.owner);
                var state = handle.state().orElseThrow();
                // Sources are retained permanently. Footprint membership changes
                // only on admission, never on a cut, observation or load reply.
                if (indexedForestCounts.getOrDefault(handle.owner.subject(), -1) != state.sources().size()) {
                    var columns = new HashMap<ForestRegion, List<ForestryColumn>>();
                    forestries.values().forEach(home -> home.state().ifPresent(forest -> forest.sources().values().forEach(source -> {
                        var declaration = new ForestryColumn(home, source.tree().reference());
                        source.tree().declaration().footprint().forEach(column -> columns.computeIfAbsent(column, ignored -> new ArrayList<>()).add(declaration));
                    })));
                    indexedForestCounts.put(handle.owner.subject(), state.sources().size());
                    bindings.forestColumns = columns.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey,
                            entry -> entry.getValue().stream().sorted(Comparator.comparing(value -> value.tree().id())).toList()));
                }
                if (opened && forestries.values().stream().allMatch(value -> value.state().isPresent())) bindings.forestsRecovered.complete(null);
                ready.run(); return this;
            }).onMessage(ExtractionPublished.class, message -> {
                var handle = extractions.get(message.projection().state().owner().subject());
                var priorJobs = handle.state().map(ExtractionOwnerState::jobs).orElse(Map.of());
                handle.published(message.projection());
                bindings.nativeBodyChanges(priorJobs, handle.state().orElseThrow().jobs());
                var state = handle.state().orElseThrow();
                if (indexedMiningSources.get(handle.owner.subject()) != state.sources()) {
                    // Admission/face extension changes source-column membership;
                    // depletion and load/work replies do not rebuild this index.
                    var layouts = state.sources().entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().deposit().site().layout()));
                    if (!layouts.equals(indexedMiningLayouts.get(handle.owner.subject()))) {
                        var columns = new HashMap<ExtractionGeometryIndex.Chunk, List<MiningColumn>>();
                        extractions.values().forEach(home -> home.state().ifPresent(mines -> mines.sources().values().forEach(source -> {
                            var declaration = new MiningColumn(home, source.deposit().site().id());
                            MiningSurface.regions(source.deposit()).forEach(column -> columns.computeIfAbsent(new ExtractionGeometryIndex.Chunk(column.chunkX(), column.chunkZ()), ignored -> new ArrayList<>()).add(declaration));
                        })));
                        indexedMiningLayouts.put(handle.owner.subject(), layouts);
                        bindings.miningColumns = columns.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey,
                                entry -> entry.getValue().stream().sorted(Comparator.comparing(value -> value.site())).toList()));
                    }
                    indexedMiningSources.put(handle.owner.subject(), state.sources());
                }
                if (opened && extractions.values().stream().allMatch(value -> value.state().isPresent())) bindings.minesRecovered.complete(null);
                bindings.economicClientReady(message.projection().state().owner()); ready.run(); return this;
            }).onMessage(FinancePublished.class, message -> {
                financePublished(finance, economies, trades, bindings, ready, message.projection()); return this;
            }).onMessage(TradePublished.class, message -> {
                tradePublished(trades, economies, bindings, ready, message.projection()); return this;
            }).onMessage(TransportPublished.class, message -> {
                var handle = transports.get(message.projection().state().owner().subject());
                var priorJob = handle.state().flatMap(TransportOwnerState::job);
                handle.published(message.projection());
                var mission = handle.state().orElseThrow().job();
                bindings.nativeBodyChange(priorJob, mission, job -> job.admissions().keySet());
                var dispatcher = handle.owner.subject();
                // The native reply may already have advanced the handle.
                var notified = mission.isPresent() ? notifiedMissions.put(dispatcher, mission.orElseThrow())
                        : notifiedMissions.remove(dispatcher);
                var priorPhase = Optional.ofNullable(notified).map(TransportJob::phase);
                if (!priorPhase.equals(mission.map(TransportJob::phase))) {
                    bindings.economicClientReady(economies.get(dispatcher).owner);
                    mission.or(() -> Optional.ofNullable(notified)).map(TransportJob::requester).ifPresent(bindings::economicClientReady);
                }
                bindings.economicClientReady(message.projection().state().owner()); ready.run(); return this;
            }).onMessage(LogisticsPublished.class, message -> {
                var handle = logistics.get(message.projection().state().owner().subject());
                var priorPickups = SettlementProductionPlanning.pickupCommitments(notifiedCouriers.getOrDefault(handle.owner.subject(), Map.of()).values());
                handle.published(message.projection());
                var jobs = handle.state().orElseThrow().jobs();
                if (!priorPickups.equals(SettlementProductionPlanning.pickupCommitments(jobs.values()))) bindings.staffingReady(handle.owner.subject());
                bindings.nativeBodyChanges(notifiedCouriers.getOrDefault(handle.owner.subject(), Map.of()), jobs);
                notifiedCouriers.put(handle.owner.subject(), jobs);
                bindings.economicClientReady(message.projection().state().owner()); ready.run(); return this;
            }).onMessage(BehaviourPublished.class, message -> {
                var publication = message.projection(); var handle = behaviours.get(publication.state().owner().subject());
                var priorJobs = handle.state().map(ResidentBehaviourState::jobs).orElse(Map.of());
                handle.published(publication);
                bindings.nativeBodyChanges(priorJobs, handle.state().orElseThrow().jobs()); ready.run(); return this;
            }).onMessage(ClinicalPublished.class, message -> {
                var handle = clinicals.get(message.projection().state().owner().subject());
                var priorSession = handle.state().flatMap(ClinicalOwnerState::session);
                handle.published(message.projection());
                bindings.nativeBodyChange(priorSession, handle.state().orElseThrow().session(), session -> session.participants().keySet());
                message.projection().state().recovery().keySet().forEach(bindings::nativeBodyReady);
                bindings.economicClientReady(message.projection().state().owner()); ready.run(); return this;
            }).onMessage(CultivationPublished.class, message -> {
                var handle = cultivations.get(message.projection().state().owner().subject());
                handle.published(message.projection());
                var jobs = handle.state().orElseThrow().jobs();
                bindings.nativeBodyChanges(notifiedFarmers.getOrDefault(handle.owner.subject(), Map.of()), jobs);
                notifiedFarmers.put(handle.owner.subject(), jobs);
                bindings.economyReady(handle.owner);
                bindings.economicCompletionReady(handle.owner);
                var state = handle.state().orElseThrow();
                var layouts = state.fields().cycles().entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> entry.getValue().layout()));
                var previous = homeManagedFields.getOrDefault(handle.owner.subject(), Map.of());
                if (!previous.equals(layouts)) {
                    var all = new HashMap<>(bindings.managedFields); previous.keySet().forEach(all::remove); all.putAll(layouts);
                    bindings.managedFields = Map.copyOf(all); homeManagedFields.put(handle.owner.subject(), layouts);
                    var columns = new HashMap<ResourceFieldLayout.ChunkColumn, List<FrontierV3OwnedFieldSources.Declaration>>();
                    homeManagedFields.forEach((home, fields) -> fields.forEach((site, layout) -> {
                        var declaration = new FrontierV3OwnedFieldSources.Declaration(cultivations.get(home), site);
                        layout.occupiedChunks().forEach(column -> columns.computeIfAbsent(column, ignored -> new ArrayList<>()).add(declaration));
                    }));
                    bindings.fieldColumns = columns.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey,
                            entry -> entry.getValue().stream().sorted(Comparator.comparing(FrontierV3OwnedFieldSources.Declaration::site)).toList()));
                }
                if (opened && cultivations.values().stream().allMatch(value -> value.state().isPresent())) bindings.fieldsRecovered.complete(null);
                ready.run(); return this;
            }).onMessage(StationPublished.class, message -> {
                var state = message.projection().state();
                var station = stations.get(state.owner().subject());
                var prior = notifiedStations.get(state.owner().subject());
                boolean recovered = station.state().isEmpty();
                station.published(message.projection());
                if (recovered && FrontierV3OwnedProductionStations.hasCurrentDeadline(state))
                    bindings.economicCompletionReady(state.owner());
                var home = activities.get(state.home()); if (home != null) home.actor.tell(new PersistentSettlementActivity.StationChanged(state));
                bindings.nativeStockReady(state.home()); bindings.economicClientReady(message.projection().state().owner());
                boolean freshNotification = prior == null || state.revision() > prior.revision();
                if (freshNotification) notifiedStations.put(state.owner().subject(), state);
                if (freshNotification && ProductionExecutionProgramme.changed(prior, state)) {
                    // Consumers relay readiness to their exact retained operation,
                    // including when its previous review is still in flight.
                    station.lifecycleChanged();
                    var economy = economies.get(state.home());
                    if (economy != null) bindings.economicClientReady(economy.owner);
                    var courier = logistics.get(state.home());
                    if (courier != null) bindings.economicClientReady(courier.owner);
                }
                bindings.staffingReady(state.home()); ready.run(); return this;
            }).onMessage(ActivityPublished.class, message -> {
                var handle = activities.get(message.projection().state().owner().subject());
                handle.published(message.projection());
                var people = handle.state().orElseThrow().people();
                bindings.nativeBodyChanges(notifiedHouseholds.getOrDefault(handle.owner.subject(), Map.of()), people,
                        (before, after) -> before.meal().equals(after.meal()) && before.production().equals(after.production()));
                notifiedHouseholds.put(handle.owner.subject(), people);
                bindings.economicClientReady(message.projection().state().owner()); ready.run(); return this;
            }).onMessage(EconomyPublished.class, message -> {
                var state = message.projection().state(); var owner = state.owner();
                // Native receipt adoption can precede this publication. Wake
                // consumers against the last NOTIFIED state, not the handle
                // which may already contain precisely this decision.
                var prior = Optional.ofNullable(notifiedEconomies.put(owner.subject(), state));
                economies.get(owner.subject()).published(message.projection()); bindings.responseReady(owner.subject());
                if (prior.map(value -> value.productionAdmitted() != state.productionAdmitted()).orElse(true)) {
                    bindings.homeStations(owner.subject()).forEach(station -> bindings.economicClientReady(station.owner));
                    var logisticsOwner = logistics.get(owner.subject()); if (logisticsOwner != null) bindings.economicClientReady(logisticsOwner.owner);
                    var forestOwner = forestries.get(owner.subject()); if (forestOwner != null) bindings.economicClientReady(forestOwner.owner);
                    bindings.economicClientReady(owner);
                }
                var supply = state.production().map(SettlementProductionPlan::supply);
                var previousSupply = prior.flatMap(SettlementEconomyState::production).map(SettlementProductionPlan::supply);
                if (!prior.flatMap(SettlementEconomyState::production).map(SettlementProductionPlan::shortfalls).orElse(Map.of())
                        .equals(state.production().map(SettlementProductionPlan::shortfalls).orElse(Map.of()))) {
                    var mine = extractions.get(owner.subject()); if (mine != null) bindings.economicClientReady(mine.owner);
                    var field = cultivations.get(owner.subject()); if (field != null) bindings.economicClientReady(field.owner);
                }
                if (!previousSupply.map(plan -> plan.preferredPurchaseQuantities()).orElse(Map.of())
                        .equals(supply.map(plan -> plan.preferredPurchaseQuantities()).orElse(Map.of()))
                        || !previousSupply.map(plan -> plan.preferredPurchaseSpending()).orElse(Map.of())
                                .equals(supply.map(plan -> plan.preferredPurchaseSpending()).orElse(Map.of()))) {
                    var trade = trades.get(owner.subject());
                    if (trade != null) bindings.economicClientReady(trade.owner);
                }
                if (prior.map(value -> !value.permissions().equals(state.permissions())).orElse(true)) {
                    var dispatch = transports.get(owner.subject());
                    if (dispatch != null) dispatch.offers.keySet().forEach(bindings::economicClientReady);
                }
                var personal = behaviours.get(owner.subject());
                if (personal != null && prior.map(value -> !value.permissions().equals(state.permissions())).orElse(true)) {
                    // A work offer changes the reason for optional activity, not its
                    // authority. Its own owner still performs seat/body cleanup.
                    var formerWorkers = new HashSet<SubjectId>();
                    prior.ifPresent(value -> value.permissions().priorities().values().forEach(people -> formerWorkers.addAll(people.keySet())));
                    personal.state().ifPresent(value -> value.jobs().values().stream()
                            .filter(job -> job.purpose() == ResidentBehaviourState.Purpose.LEISURE && !formerWorkers.contains(job.actor())
                                && state.permissions().priorities().values().stream().anyMatch(people -> people.containsKey(job.actor())))
                            .forEach(job -> personal.readyActors.add(job.actor())));
                    if (!personal.readyActors.isEmpty()) bindings.economyReady(personal.owner);
                }
                offerSecurityPeer(owner.subject(), new PersistentSettlementSecurity.EconomyChanged(message.projection()));
                var household = activities.get(owner.subject()); if (household != null) household.actor.tell(new PersistentSettlementActivity.EconomyChanged(message.projection().state()));
                bindings.economicClientReady(message.projection().state().owner()); ready.run(); return this;
            }).onMessage(ResidentPublished.class, message -> {
                var publication = message.projection(); var person = residents.get(publication.state().owner().subject());
                if (person == null || !person.authorityId().equals(publication.state().owner())) throw new IllegalArgumentException("security directory received a foreign resident publication");
                var transport = transports.get(person.declaration().settlementId()); if (transport != null) transport.actor.tell(new PersistentTransport.AuthorityChanged(publication));
                if (person.declaration().initialLocation().kind() == ActorKind.RESIDENT) {
                    offerSecurityPeer(person.declaration().settlementId(), new PersistentSettlementSecurity.AuthorityPublished(publication));
                    var household = activities.get(person.declaration().settlementId());
                    if (household != null) household.actor.tell(new PersistentSettlementActivity.AuthorityChanged(publication));
                    var cultivation = cultivations.get(person.declaration().settlementId()); if (cultivation != null) cultivation.actor.tell(new PersistentCultivation.AuthorityChanged(publication));
                    var mine = extractions.get(person.declaration().settlementId()); if (mine != null) mine.actor.tell(new PersistentExtraction.AuthorityChanged(publication));
                    var trader = trades.get(person.declaration().settlementId()); if (trader != null) trader.actor.tell(new PersistentTrade.AuthorityChanged(publication));
                    var courier = logistics.get(person.declaration().settlementId()); if (courier != null) courier.actor.tell(new PersistentLogistics.AuthorityChanged(publication));
                    var personal = behaviours.get(person.declaration().settlementId()); if (personal != null) personal.actor.tell(new PersistentResidentBehaviour.AuthorityChanged(publication));
                    var clinical = clinicals.get(person.declaration().settlementId()); if (clinical != null) clinical.actor.tell(new PersistentClinical.AuthorityChanged(publication));
                    var forest = forestries.get(person.declaration().settlementId()); if (forest != null) forest.actor.tell(new PersistentForestry.AuthorityChanged(publication));
                }
                bindings.nativeBodyReady(publication.state().owner().subject());
                bindings.staffingReady(person.declaration().settlementId());
                publication.state().current().map(ResidentAuthorityState.Grant::controller).ifPresent(bindings::economicClientReady);
                publication.state().pending().map(value -> value.change().operation().producer()).ifPresent(bindings::economicClientReady);
                publication.state().lastCompleted().map(value -> value.operation().producer()).ifPresent(bindings::economicClientReady);
                bindings.responseReady(person.declaration().settlementId()); ready.run(); return this;
            }).onMessage(EquipmentPublished.class, message -> {
                var publication=equipmentPublication(message.publication());var item=items.get(publication.state().owner().subject());
                var priorMenuMove=item.state().map(ExactEquipmentState::containerMove);
                item.published(publication);
                if (message.publication() instanceof PersistentExactEquipment.ColdProjection cold) {
                    if (!publication.state().coldUse().pending().filter(value -> value.request().equals(cold.request()) && value.lease().isPresent()).isPresent())
                        throw new IllegalArgumentException("COLD publication lost its exact admitted item update");
                    cold.acknowledgement().tell(new PersistentExactEquipment.ColdProjectionAdopted(cold.request(), publication.sequence()));
                }
                if(opened)bindings.equipment.putIfAbsent(item.owner.subject(),item);
                if(message.publication() instanceof PersistentExactEquipment.Recovered recovered) {
                    var address=recovered.address().persistenceId();var expected=birthRequests.remove(address);
                    if(expected!=null && !expected.equals(recovered.declaration()))throw new IllegalStateException("equipment owner acknowledged another creation request");
                    var replies=birthReplies.remove(address);
                    if(replies!=null)for(var reply:replies)reply.tell(new CreationReceipt(recovered.declaration(),publication));
                }
                var cultivation = cultivations.get(publication.state().lastItem().economicOwnerId());
                if (cultivation != null) cultivation.actor.tell(new PersistentCultivation.ToolChanged(publication));
                var mine = extractions.get(publication.state().lastItem().economicOwnerId()); if (mine != null) mine.actor.tell(new PersistentExtraction.ToolChanged(publication));
                var forest = forestries.get(publication.state().lastItem().economicOwnerId()); if (forest != null) forest.actor.tell(new PersistentForestry.ToolChanged(publication));
                if(!priorMenuMove.equals(item.state().map(ExactEquipmentState::containerMove)))bindings.nativeMenuMoveReady(item.owner.subject());
                if(item.state().orElseThrow().groundPickup().pending().isPresent())bindings.nativeExactReady(item.owner.subject());
                if(item.state().orElseThrow().playerToss().pending().isPresent())bindings.nativeTossReady(item.owner.subject());
                if(item.state().orElseThrow().groundLoss().active())bindings.nativeLossReady(item.owner.subject());
                var home = homes.get(publication.state().lastItem().economicOwnerId());
                if (home != null) {
                    if(message.publication() instanceof PersistentExactEquipment.Recovered recovered && opened)
                        offerSecurityPeer(home.owner().subject(), new PersistentSettlementSecurity.RegisterEquipment(recovered.declaration(),item.actor,publication));
                    else offerSecurityPeer(home.owner().subject(), new PersistentSettlementSecurity.EquipmentChanged(publication)); bindings.responseReady(home.owner().subject());
                }
                bindings.staffingReady(publication.state().lastItem().economicOwnerId());
                publication.state().meleeUse().lastClosed().ifPresent(closed -> {
                    var fight = fights.get(closed.observed().request().operation().producer().subject());
                    if (fight != null) fight.actor.tell(new PersistentCombat.EquipmentChanged(publication, closed.observed().atTick()));
                });
                ready.run();advanceDiscovery();return this;
            }).onMessage(ResourcePublished.class,message->{
                var publication=message.projection();var handle=resources.get(publication.state().owner().subject());
                var state = publication.state(); var settlement = handle.owner.subject();
                var before = publication.sharedStockChanged() ? handle.read().map(bindings::stockActors).orElse(Set.of()) : Set.<SubjectId>of();
                handle.published(publication);
                // Compare the last notified image: native admission may already
                // have published this state to the handle before this message.
                var planImage = state.allocations().plan();
                if (!planImage.equals(notifiedStockPlans.put(settlement, planImage)))
                    bindings.economicClientReady(state.owner());
                if (publication.sharedStockChanged()) {
                    var after = bindings.stockActors(handle.read().orElseThrow()); bindings.stockActors(handle, before, after);
                    var affected = new HashSet<>(before); affected.addAll(after); wakeDeadBodies(affected);
                    if (!publication.read().nativeIntentions().isEmpty()) bindings.nativeStockReady(settlement);
                }
                var home = homes.get(settlement);
                if (home != null && (publication.sharedStockChanged() || publication.changedClients().stream().anyMatch(client -> client.kind() == CanonicalOwnerId.Kind.COMBAT)))
                    offerSecurityPeer(home.owner().subject(), new PersistentSettlementSecurity.StockChanged(state, publication.changedClients()));
                var household = activities.get(settlement);
                if (household != null && publication.concerns(household.owner)) { household.actor.tell(new PersistentSettlementActivity.StockChanged(state)); bindings.economyReady(household.owner); }
                if (publication.sharedStockChanged()) for (var station : homeStations.getOrDefault(settlement, List.of())) {
                    station.actor.tell(new PersistentProductionStation.StockChanged(state)); bindings.economicClientReady(station.owner);
                }
                var cultivation = cultivations.get(settlement); if (cultivation != null && publication.concerns(cultivation.owner)) { cultivation.actor.tell(new PersistentCultivation.StockChanged(state));
                    bindings.economicClientReady(cultivation.owner); }
                var mine = extractions.get(settlement); if (mine != null && publication.concerns(mine.owner)) { mine.actor.tell(new PersistentExtraction.StockChanged(state)); bindings.economicClientReady(mine.owner); }
                var courier = logistics.get(settlement); if (courier != null && publication.concerns(courier.owner)) { courier.actor.tell(new PersistentLogistics.StockChanged(state)); bindings.economicClientReady(courier.owner); }
                var clinical = clinicals.get(settlement); if (clinical != null && publication.concerns(clinical.owner)) { clinical.actor.tell(new PersistentClinical.StockChanged(state)); bindings.economicClientReady(clinical.owner); }
                var forest = forestries.get(settlement); if (forest != null && publication.concerns(forest.owner)) { forest.actor.tell(new PersistentForestry.StockChanged(state)); bindings.economicClientReady(forest.owner); }
                publication.changedClients().forEach(bindings::economicClientReady);
                if (publication.sharedStockChanged()) {
                    bindings.staffingReady(settlement);
                    bindings.responseReady(settlement);
                }
                ready.run(); return this;
            }).onMessage(CombatPublished.class, message -> {
                var state = message.projection().state(); fights.get(state.owner().subject()).published(message.projection());
                encounters.get(fightHomes.get(state.owner().subject())).actor.tell(new PersistentEncounter.CombatChanged(state)); ready.run(); return this;
            }).onMessage(EncounterPublished.class, message -> {
                var id = message.projection().state().owner().subject(); var handle = encounters.get(id);
                boolean recovered = handle.view().filter(value -> value.lifetime().equals(message.projection().lifetime())).isEmpty();
                handle.published(message.projection());
                if (recovered) {
                    homes.get(id).view().ifPresent(value -> handle.actor.tell(new PersistentEncounter.HomeChanged(value.state())));
                    fightHomes.forEach((duty, home) -> { if (home.equals(id)) fights.get(duty).state()
                        .ifPresent(value -> handle.actor.tell(new PersistentEncounter.CombatChanged(value))); });
                }
                ready.run(); return this;
            }).onMessage(Stopped.class, message -> {
                var owner = message.owner();
                if (owner.kind() == CanonicalOwnerId.Kind.SETTLEMENT_SECURITY) homes.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY) activities.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.FINANCE) finance.failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.TRADE) trades.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.TRANSPORT) transports.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.LOGISTICS) logistics.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR) behaviours.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.CLINICAL) clinicals.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.LAND_USE) land.failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.CULTIVATION) {
                    cultivations.get(owner.subject()).failed = true;
                    bindings.fieldsRecovered.completeExceptionally(new IllegalStateException("cultivation owner stopped before field source recovery"));
                }
                else if (owner.kind() == CanonicalOwnerId.Kind.EXTRACTION) {
                    extractions.get(owner.subject()).failed = true;
                    bindings.minesRecovered.completeExceptionally(new IllegalStateException("mining owner stopped before source recovery"));
                }
                else if (owner.kind() == CanonicalOwnerId.Kind.FORESTRY) {
                    forestries.get(owner.subject()).failed = true;
                    bindings.forestsRecovered.completeExceptionally(new IllegalStateException("forest owner stopped before source recovery"));
                }
                else if (owner.kind() == CanonicalOwnerId.Kind.PRODUCTION_STATION) stations.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY) economies.get(owner.subject()).failed = true;
                else if (owner.kind() == CanonicalOwnerId.Kind.EXACT_CUSTODY) items.get(owner.subject()).failed = true;
                else if(owner.kind()==CanonicalOwnerId.Kind.RESOURCE_CUSTODY)resources.get(owner.subject()).failed=true;
                else if (owner.kind() == CanonicalOwnerId.Kind.COMBAT_COORDINATION) encounters.get(owner.subject()).failed = true;
                else fights.get(owner.subject()).failed = true;
                ready.run(); return this;
            }).onSignal(PostStop.class, ignored -> {
                bindings.catalogueReady.completeExceptionally(new IllegalStateException("resource directory stopped before catalogue readiness"));
                return this;
            }).build();
        }
        private Map<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>> equipmentPeers(SubjectId home) {
            var result = new LinkedHashMap<CanonicalOwnerId, ActorRef<PersistentExactEquipment.Command>>();
            homeItems.getOrDefault(home,Map.of()).forEach((owner,item)->result.put(owner,item.actor));return Map.copyOf(result);
        }
        private Behavior<Command> stopOwners() {
            bindings.catalogueReady.completeExceptionally(new IllegalStateException("resource directory stopped before catalogue readiness"));
            var remaining = new HashSet<ActorRef<?>>();
            getContext().getChildren().forEach(remaining::add);
            if (remaining.isEmpty()) return Behaviors.stopped();
            for (var child : remaining) {
                getContext().unwatch(child);
                getContext().watchWith(child, new ChildStopped(child));
                child.<OwnerStop>unsafeUpcast().tell(OwnerStop.INSTANCE);
            }
            return Behaviors.receive(Command.class).onMessage(ChildStopped.class, stopped -> {
                remaining.remove(stopped.child());
                return remaining.isEmpty() ? Behaviors.stopped() : Behaviors.same();
            }).onAnyMessage(ignored -> Behaviors.same()).build();
        }
        private void wakeDeadBodies(Set<SubjectId> actors) {
            for(var actor:actors) {
                var resident=residents.get(actor);
                if(resident!=null && resident.authorityView().flatMap(view->view.state().death()).isPresent())bindings.nativeBodyReady(actor);
            }
        }
        private void continueOpen() {
            if(opened)return;
            int inputs=equipment.size()+stock.size();
            int end=Math.min(inputs,offset+8);
            while(offset<end) {
                if(offset<equipment.size())spawn(equipment.get(offset));else spawn(stock.get(offset-equipment.size()));offset++;
            }
            if(offset<inputs){getContext().getSelf().tell(new Continue());return;}
            if(!discoveryStarted){discoveryStarted=true;queryEquipmentPage();return;}
            if(!discoveryDone || !recoveringItems.isEmpty())return;
            if (tradeStocks == null) tradeStocks = resources.values().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(value -> value.owner, value -> value.actor));
            int total=inputs+bootstrap.settlements().size();end=Math.min(total,offset+8);
            while(offset<end){spawn(bootstrap.settlements().get(offset-inputs));offset++;}
            if(offset<total){getContext().getSelf().tell(new Continue());return;}
            bindings.homes=Map.copyOf(homes);bindings.economies=Map.copyOf(economies);bindings.activities=Map.copyOf(activities);bindings.stations=Map.copyOf(stations);bindings.cultivations=Map.copyOf(cultivations);
                    bindings.behaviours=Map.copyOf(behaviours); bindings.clinicals=Map.copyOf(clinicals); bindings.logistics=Map.copyOf(logistics); bindings.trades=Map.copyOf(trades); bindings.transports=Map.copyOf(transports);
            trades.values().forEach(value -> value.actor.tell(new PersistentTrade.Peers(value.state().map(TradeOwnerState::participant)
                    .orElseGet(() -> GoodsParticipantDeclarations.initial(bootstrap).participants().get(value.owner.subject())).known().stream()
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(peer -> trades.get(peer.settlementId()).owner, peer -> trades.get(peer.settlementId()).actor)))));
            bindings.stationsByHome = homeStations.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey,
                    entry -> entry.getValue().stream().sorted(Comparator.comparing(value -> value.owner.subject())).toList()));
            bindings.residentHomes=OwnedActorDeclaration.of(bootstrap).values().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(OwnedActorDeclaration::id,OwnedActorDeclaration::settlementId));
            bindings.extractions=Map.copyOf(extractions);bindings.forestries=Map.copyOf(forestries);bindings.equipment.putAll(items);
            bindings.equipmentStorages.putAll(declaredStorages);bindings.equipmentSources.putAll(declaredStorages);bindings.encounters=Map.copyOf(encounters);bindings.resources=Map.copyOf(resources);
            var byContainer=new HashMap<SubjectId,List<ResourceHandle>>();
            resources.values().forEach(value->value.sources.keySet().forEach(container->byContainer.computeIfAbsent(container,missing->new ArrayList<>()).add(value)));
            bindings.containerStocks=byContainer.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(Map.Entry::getKey,entry->List.copyOf(entry.getValue())));
            bindings.residentStockInputs=OwnedActorDeclaration.of(bootstrap).values().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(OwnedActorDeclaration::id,
                    declaration->Optional.ofNullable(resources.get(declaration.settlementId()))));
            bindings.mobileActors = OwnedActorDeclaration.of(bootstrap).values().stream().flatMap(actor -> actor.attachedStorage().stream())
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::actorId, java.util.function.Function.identity()));
            bindings.mobileContainers = bindings.mobileActors.values().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                    io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::containerId, java.util.function.Function.identity()));
            opened=true;
            if (cultivations.values().stream().allMatch(value -> value.state().isPresent())) bindings.fieldsRecovered.complete(null);
            if (forestries.values().stream().allMatch(value -> value.state().isPresent())) bindings.forestsRecovered.complete(null);
            if (extractions.values().stream().allMatch(value -> value.state().isPresent())) bindings.minesRecovered.complete(null);
            bindings.catalogueReady.complete(null); ready.run();
        }
        private void queryEquipmentPage() {
            pageInFlight=true;pageReceived=false;
            getContext().pipeToSelf(PersistentExactEquipment.storedPage(getContext().getSystem(),registration,discoveryAfter,64),EquipmentPage::new);
        }
        private static CanonicalOwnerId peerOwner(PersistentSettlementSecurity.Command update) {
            if (update instanceof PersistentSettlementSecurity.EquipmentChanged item) return item.projection().state().owner();
            if (update instanceof PersistentSettlementSecurity.RegisterEquipment item) return item.current().state().owner();
            if (update instanceof PersistentSettlementSecurity.AuthorityPublished person) return person.projection().state().owner();
            if (update instanceof PersistentSettlementSecurity.StockChanged stock) return stock.state().owner();
            if (update instanceof PersistentSettlementSecurity.EconomyChanged economy) return economy.projection().state().owner();
            throw new IllegalArgumentException("not a peer publication");
        }
        private static long peerRevision(PersistentSettlementSecurity.Command update) {
            if (update instanceof PersistentSettlementSecurity.EquipmentChanged item) return item.projection().sequence();
            if (update instanceof PersistentSettlementSecurity.RegisterEquipment item) return item.current().sequence();
            if (update instanceof PersistentSettlementSecurity.AuthorityPublished person) return person.projection().sequence();
            if (update instanceof PersistentSettlementSecurity.StockChanged stock) return stock.state().revision();
            if (update instanceof PersistentSettlementSecurity.EconomyChanged economy) return economy.projection().sequence();
            throw new IllegalArgumentException("not a peer publication");
        }
        private static PersistentSettlementSecurity.Command mergeSecurityPeer(PersistentSettlementSecurity.Command before, PersistentSettlementSecurity.Command after) {
            var latest = peerRevision(before) > peerRevision(after) ? before : after;
            if (before instanceof PersistentSettlementSecurity.StockChanged a && after instanceof PersistentSettlementSecurity.StockChanged b) {
                var clients = new HashSet<>(a.clients()); clients.addAll(b.clients());
                return new PersistentSettlementSecurity.StockChanged(((PersistentSettlementSecurity.StockChanged) latest).state(), clients);
            }
            return latest;
        }
        private void offerSecurityPeer(SubjectId home, PersistentSettlementSecurity.Command update) {
            var delivery = securityPeerDelivery.computeIfAbsent(home, ignored -> new AcknowledgedPublicationQueue<>(Directory::mergeSecurityPeer));
            delivery.offer(new PeerKey(peerOwner(update), update instanceof PersistentSettlementSecurity.RegisterEquipment), update);
            drainSecurityPeers(home);
        }
        private void drainSecurityPeers(SubjectId home) { drainSecurityPeers(home, false); }
        private void drainSecurityPeers(SubjectId home, boolean probe) {
            var delivery = securityPeerDelivery.get(home); if (delivery == null || homes.get(home).view().isEmpty()) return;
            var batch = delivery.begin(16, probe).orElse(null); if (batch == null) return;
            var target = homes.get(home).actor();
            batch.values().values().forEach(target::tell);
            getContext().pipeToSelf(AskPattern.<PersistentSettlementSecurity.Command, PersistentSettlementSecurity.PeerRead>ask(target,
                    reply -> new PersistentSettlementSecurity.PeerBarrier(List.copyOf(batch.values().values()), reply), java.time.Duration.ofSeconds(3), getContext().getSystem().scheduler()),
                    (read, error) -> new PeerDeliveryDone(home, batch.token(), read, error));
        }
        private void advanceDiscovery() {
            if(!discoveryStarted || pageInFlight || !pageReceived || !recoveringItems.isEmpty() || opened)return;
            if(discoveryDone)getContext().getSelf().tell(new Continue());else queryEquipmentPage();
        }
        private PersistentExactEquipment.Projection equipmentPublication(PersistentExactEquipment.Publication publication) {
            if (publication instanceof PersistentExactEquipment.ColdProjection cold) {
                if (!items.containsKey(cold.current().state().owner().subject())) throw new IllegalArgumentException("COLD item changed before its recovered definition");
                return cold.current();
            }
            if(publication instanceof PersistentExactEquipment.Projection projection) {
                if(!items.containsKey(projection.state().owner().subject()))throw new IllegalArgumentException("equipment changed before its recovered definition");
                return projection;
            }
            var recovered=(PersistentExactEquipment.Recovered)publication;
            if(!registration.equals(recovered.address().world()))throw new IllegalArgumentException("equipment recovery belongs to another registered world");
            var actor=itemAddresses.get(recovered.address().persistenceId());
            if(actor==null)throw new IllegalArgumentException("unsolicited equipment recovery");
            var seed=recovered.declaration().source();var owner=recovered.current().state().owner();
            if(seed instanceof ProducedEquipmentOrigin manufactured)manufactured.physicalCustody().ifPresent(lease->
                    bindings.provider(new EquipmentContainerMove.StationOutput(manufactured.container(),manufactured.surface(),lease)));
            if(!homeIds.contains(seed.item().economicOwnerId()))
                throw new IllegalArgumentException("equipment definition has no declared economic settlement");
            var known=items.get(owner.subject());
            if(known==null) {
                seed.warehouse().ifPresent(storage->declareStorage(declaredStorages,storage));
                registerItem(new EquipmentHandle(seed,owner,actor,bindings));
            }else if(!known.owner.equals(owner) || !known.seed.equals(seed) || !known.actor.equals(actor))
                throw new IllegalArgumentException("equipment recovery contradicts an existing address or immutable source");
            var previous=itemDefinitions.putIfAbsent(owner.subject(),recovered.declaration());
            if(previous!=null && !previous.equals(recovered.declaration()))throw new IllegalStateException("equipment owner definition changed across recovery");
            recoveringItems.remove(recovered.address().persistenceId());return recovered.current();
        }
        private void admitEquipment(AdmitEquipment message) {
            var declared=message.declaration();
            var source = declared.source();
            if (!opened || !declared.world().equals(registration) || !declared.initial().equals(source.initial(bootstrap.worldId()))
                    || !homeIds.contains(source.item().economicOwnerId()))
                throw new IllegalArgumentException("equipment admission lacks its registered origin and complete initial permission");
            switch (source) {
                case ProducedEquipmentOrigin manufactured -> {
                    if (!manufactured.item().condition().equals(bootstrap.ruleset().tools().require(manufactured.item().itemKind()).pristine()))
                        throw new IllegalArgumentException("manufactured resource has another registered tool lifetime");
                }
                case ObservedEquipmentOrigin observed -> {
                    var stock = resources.get(observed.item().economicOwnerId());
                    var storage = stock == null ? null : stock.sources.get(observed.container().id());
                    if (!observed.registration().equals(registration) || storage == null || !storage.container().equals(observed.container())
                            || !storage.surface().equals(observed.surface()) || !storage.custody().equals(observed.source().custody())
                            || bootstrap.ruleset().tools().find(observed.item().itemKind()).isEmpty())
                        throw new IllegalArgumentException("observed equipment has no declared current storage or tool definition");
                    bindings.provider(observed.warehouse().orElseThrow());
                }
                case ExactEquipmentGenesis ignored -> throw new IllegalArgumentException("bootstrap equipment is not a dynamic admission");
            }
            var owner=declared.initial().owner();var address=PersistentExactEquipment.address(registration,owner);var known=itemDefinitions.get(owner.subject());
            if(known!=null) {
                if(!known.equals(declared))throw new IllegalArgumentException("equipment identity already has another creation");
                var item=items.get(owner.subject());var state=item.state().orElseThrow();
                message.reply().tell(new CreationReceipt(known,new PersistentExactEquipment.Projection(state.revision(),state)));return;
            }
            var pending=birthRequests.putIfAbsent(address.persistenceId(),declared);
            if(pending!=null && !pending.equals(declared))throw new IllegalArgumentException("competing equipment creation requests");
            var replies=birthReplies.computeIfAbsent(address.persistenceId(),ignored->new LinkedHashSet<>());
            if(replies.size()>=128)throw new IllegalStateException("equipment creation reply retention exceeded the owner mailbox bound");
            replies.add(message.reply());
            if(itemAddresses.containsKey(address.persistenceId()))return;
            var actor=getContext().spawn(PersistentExactEquipment.create(declared,rules.equipment(),equipmentPublications),"produced-item-"+key(owner.subject()));
            itemAddresses.put(address.persistenceId(),actor);recoveringItems.add(address.persistenceId());
            getContext().watchWith(actor,new EquipmentStopped(address));
        }
        private void registerItem(EquipmentHandle item) {
            if(!homeIds.contains(item.seed.item().economicOwnerId()) || items.putIfAbsent(item.owner.subject(),item)!=null)
                throw new IllegalArgumentException("equipment item identity or economic home is already occupied or unknown");
            homeItems.computeIfAbsent(item.seed.item().economicOwnerId(),ignored->new LinkedHashMap<>()).put(item.owner,item);
            bindings.homeEquipment.compute(item.seed.item().economicOwnerId(), (home, current) -> {
                var added = new ArrayList<>(current == null ? List.<EquipmentHandle>of() : current); added.add(item); return List.copyOf(added);
            });
            var cultivation = cultivations.get(item.seed.item().economicOwnerId());
            if (cultivation != null) cultivation.actor.tell(new PersistentCultivation.ToolRegistered(item.owner, item.actor));
            var mine = extractions.get(item.seed.item().economicOwnerId()); if (mine != null) mine.actor.tell(new PersistentExtraction.ToolRegistered(item.owner, item.actor));
            var forest = forestries.get(item.seed.item().economicOwnerId()); if (forest != null) forest.actor.tell(new PersistentForestry.ToolRegistered(item.owner, item.actor));
            var source = resources.get(item.seed.item().economicOwnerId());
            if (source != null) item.actor.tell(new PersistentExactEquipment.BindColdSource(source.owner, source.actor));
        }
        private void spawn(ExactEquipmentGenesis seed) {
            var initial=seed.initial(bootstrap.worldId());var address=PersistentExactEquipment.address(registration,initial.owner());
            var actor=getContext().spawn(PersistentExactEquipment.create(new ExactEquipmentOwnerRecord.Initialized(registration,seed,initial),rules.equipment(),equipmentPublications),"item-"+key(seed.item().id()));
            if(itemAddresses.putIfAbsent(address.persistenceId(),actor)!=null)throw new IllegalStateException("equipment storage address opened twice");
            recoveringItems.add(address.persistenceId());registerItem(new EquipmentHandle(seed,initial.owner(),actor,bindings));
            getContext().watchWith(actor,new EquipmentStopped(address));
        }
        private void spawn(ResourceStockGenesis seed){
            var owner=new CanonicalOwnerId(bootstrap.worldId(),CanonicalOwnerId.Kind.RESOURCE_CUSTODY,seed.settlement());
            var actor=getContext().spawn(PersistentResourceStock.create(incarnation,seed,bootstrap.worldId(),rules.resources(),bootstrap.ruleset().production(),bootstrap.ruleset().workCatalog(),resourcePublications),"stock-"+key(seed.settlement()));
            resources.put(seed.settlement(),new ResourceHandle(seed,owner,actor));getContext().watchWith(actor,new Stopped(owner));
            homeItems.getOrDefault(seed.settlement(), Map.of()).values().forEach(item -> item.actor.tell(new PersistentExactEquipment.BindColdSource(owner, actor)));
            for (var source : seed.sources()) if (source.container().productionStation().isPresent()) {
                bindings.provider(new EquipmentContainerMove.StationOutput(source.container(), source.surface(), source.custody()));
                var initial = ProductionStationOwnerState.fresh(registration, seed.settlement(), source.container().productionStation().orElseThrow());
                var machine = getContext().spawn(PersistentProductionStation.create(incarnation, initial, source, bootstrap.ruleset().production(), bootstrap.ruleset().workCatalog(), bootstrap.ruleset().tools(), actor, stationPublications),
                        "station-" + key(initial.owner().subject()));
                var handle = new StationHandle(initial.owner(), resources.get(seed.settlement()), machine);
                stations.put(initial.owner().subject(), handle); homeStations.computeIfAbsent(seed.settlement(), ignored -> new ArrayList<>()).add(handle);
                getContext().watchWith(machine, new Stopped(initial.owner()));
            }
        }
        private void spawn(Settlement home) {
            var medicalOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.CLINICAL, home.id());
            var medicalPeople = home.residents().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(person -> person.id(), person -> residents.get(person.id()).authority()));
            var medical = getContext().spawn(PersistentClinical.create(incarnation, ClinicalOwnerState.fresh(medicalOwner, medicalPeople.keySet()), bootstrap.ruleset().clinical(),
                    medicalPeople, resources.get(home.id()).actor, clinicalPublications), "clinical-" + key(home.id()));
            clinicals.put(home.id(), new ClinicalHandle(medicalOwner, medical)); getContext().watchWith(medical, new Stopped(medicalOwner));
            home.residents().stream().flatMap(person -> residents.get(person.id()).authorityView().stream()).forEach(view -> medical.tell(new PersistentClinical.AuthorityChanged(view)));
            resources.get(home.id()).state().ifPresent(value -> medical.tell(new PersistentClinical.StockChanged(value)));
            var behaviourOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.RESIDENT_BEHAVIOUR, home.id());
            var personal = getContext().spawn(PersistentResidentBehaviour.create(incarnation, ResidentBehaviourState.fresh(behaviourOwner, medicalPeople.keySet()),
                    Set.copyOf(io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace.authored(bootstrap, home.id(),
                            io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.ZoneUse.REST)), bootstrap.ruleset().residentLife().routines(), bootstrap.ruleset().evasion(), medicalPeople,
                                behaviourPublications), "behaviour-" + key(home.id()));
            behaviours.put(home.id(), new BehaviourHandle(behaviourOwner, personal)); getContext().watchWith(personal, new Stopped(behaviourOwner));
            home.residents().stream().flatMap(person -> residents.get(person.id()).authorityView().stream()).forEach(view -> personal.tell(new PersistentResidentBehaviour.AuthorityChanged(view)));
            var transportOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.TRANSPORT, home.id());
            var fleet = OwnedActorDeclaration.of(bootstrap).values().stream().filter(value -> value.settlementId().equals(home.id())).flatMap(value -> value.attachedStorage().stream())
                    .collect(java.util.stream.Collectors.toUnmodifiableMap(io.farfrontier.palemirror.frontier.v3.model.expedition.TransportAsset::actorId, java.util.function.Function.identity()));
            var groupPeople = new HashMap<>(medicalPeople); fleet.keySet().forEach(actor -> groupPeople.put(actor, residents.get(actor).authority()));
            var transport = getContext().spawn(PersistentTransport.create(incarnation, TransportOwnerState.fresh(transportOwner, medicalPeople.keySet(), fleet), groupPeople,
                    tradeStocks, transportPublications), "transport-" + key(home.id()));
            transports.put(home.id(), new TransportHandle(transportOwner, transport)); getContext().watchWith(transport, new Stopped(transportOwner));
            residentDirectory.tell(new FrontierV3ResidentOwners.SubscribeController(transportOwner, residentPublications));
            groupPeople.keySet().stream().flatMap(actor -> residents.get(actor).authorityView().stream()).forEach(view -> transport.tell(new PersistentTransport.AuthorityChanged(view)));
            var tradeOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.TRADE, home.id());
            var trade = getContext().spawn(PersistentTrade.create(incarnation, TradeOwnerState.fresh(tradeOwner, medicalPeople.keySet(),
                    GoodsParticipantDeclarations.initial(bootstrap).participants().get(home.id())), medicalPeople,
                    tradeStocks, finance.actor, tradePublications), "trade-" + key(home.id()));
            trades.put(home.id(), new TradeHandle(tradeOwner, trade)); getContext().watchWith(trade, new Stopped(tradeOwner));
            home.residents().stream().flatMap(person -> residents.get(person.id()).authorityView().stream()).forEach(view -> trade.tell(new PersistentTrade.AuthorityChanged(view)));
            var logisticsOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.LOGISTICS, home.id());
            var couriers = getContext().spawn(PersistentLogistics.create(incarnation, LogisticsOwnerState.fresh(logisticsOwner, medicalPeople.keySet()), medicalPeople,
                    resources.get(home.id()).actor, logisticsPublications), "logistics-" + key(home.id()));
            logistics.put(home.id(), new LogisticsHandle(logisticsOwner, couriers)); getContext().watchWith(couriers, new Stopped(logisticsOwner));
            home.residents().stream().flatMap(person -> residents.get(person.id()).authorityView().stream()).forEach(view -> couriers.tell(new PersistentLogistics.AuthorityChanged(view)));
            if (land != null) {
                var initial = CultivationOwnerState.fresh(registration, home.id());
                var fieldPeople = home.residents().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(person -> person.id(), person -> residents.get(person.id()).authority()));
                var fieldItems = homeItems.getOrDefault(home.id(), Map.of()).values();
                var fieldTools = fieldItems.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(item -> item.owner.subject(), item -> new PersistentCultivation.ToolPeer(item.owner, item.actor)));
                var fieldPeers = new PersistentCultivation.Peers(fieldPeople, fieldTools,
                        home.residents().stream().flatMap(person -> residents.get(person.id()).authorityView().stream()).toList(),
                        fieldItems.stream().flatMap(item -> item.state().stream()).map(value -> new PersistentExactEquipment.Projection(value.revision(), value)).toList(), resources.get(home.id()).actor, resources.get(home.id()).state());
                var actor = getContext().spawn(PersistentCultivation.create(incarnation, initial, land.actor, bootstrap, fieldPeers, cultivationPublications,
                        bindings::landSurveys), "cultivation-" + key(home.id()));
                cultivations.put(home.id(), new CultivationHandle(initial.owner(), actor)); getContext().watchWith(actor, new Stopped(initial.owner()));
                if (bootstrap.ruleset().forestry().source() == ForestryRules.Source.NATIVE_TREES) {
                    var forestOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.FORESTRY, home.id());
                    var forestTools = fieldItems.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(item -> item.owner.subject(), item -> new PersistentForestry.ToolPeer(item.owner, item.actor)));
                    var forestPeers = new PersistentForestry.Peers(fieldPeople, forestTools, fieldPeers.authorityViews(), fieldPeers.toolViews(), fieldPeers.stock(), fieldPeers.stockView());
                    var forest = getContext().spawn(PersistentForestry.create(incarnation, ForestryOwnerState.fresh(forestOwner), land.actor, bootstrap.ruleset(), forestPeers, forestryPublications), "forestry-" + key(home.id()));
                    forestries.put(home.id(), new ForestryHandle(forestOwner, forest)); getContext().watchWith(forest, new Stopped(forestOwner));
                }
                if (bootstrap.ruleset().extraction().nativeSources().isPresent()) {
                    var mineOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.EXTRACTION, home.id());
                    var mineTools = fieldItems.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(item -> item.owner.subject(), item -> new PersistentExtraction.ToolPeer(item.owner, item.actor)));
                    var minePeers = new PersistentExtraction.Peers(fieldPeople, mineTools, fieldPeers.authorityViews(), fieldPeers.toolViews(), fieldPeers.stock(), fieldPeers.stockView());
                    var mine = getContext().spawn(PersistentExtraction.create(incarnation, ExtractionOwnerState.fresh(mineOwner), land.actor, bootstrap.ruleset(), minePeers, extractionPublications), "extraction-" + key(home.id()));
                    extractions.put(home.id(), new ExtractionHandle(mineOwner, mine, bindings::miningSupportChanged)); getContext().watchWith(mine, new Stopped(mineOwner));
                }
            }
            var coordinationOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.COMBAT_COORDINATION, home.id());
            var coordination = getContext().spawn(PersistentEncounter.create(incarnation, coordinationOwner, bootstrap.ruleset().melee(), rules.encounter(), encounterPublications),
                    "encounter-" + key(home.id()));
            encounters.put(home.id(), new EncounterHandle(coordinationOwner, coordination)); getContext().watchWith(coordination, new Stopped(coordinationOwner));
            var owner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_SECURITY, home.id());
            var people = new LinkedHashMap<CanonicalOwnerId, ActorRef<PersistentResidentAuthority.Command>>();
            for (var person : home.residents()) {
                var address = residents.get(person.id()); if (address != null) people.put(address.authorityId(), address.authority());
            }
            var actor = getContext().spawn(PersistentSettlementSecurity.create(incarnation, GuardRecruitmentState.fresh(owner, bootstrap.ruleset()),
                    bootstrap.ruleset().tools(), rules.recruitment(), new PersistentSettlementSecurity.Peers(people, equipmentPeers(home.id()),
                        Optional.ofNullable(resources.get(home.id())).map(stock->new PersistentSettlementSecurity.StockPeer(stock.owner,stock.actor,stock.sources,bootstrap.ruleset().ranged().loadSize()))),
                    new PersistentSettlementSecurity.PeerSettings(java.time.Duration.ofSeconds(3), 2, java.time.Duration.ofMillis(50)), publications), "security-" + key(home.id()));
            homes.put(home.id(), new Handle(owner, actor)); getContext().watchWith(actor, new Stopped(owner));
            homeItems.getOrDefault(home.id(),Map.of()).values().forEach(item->item.state().ifPresent(value->offerSecurityPeer(home.id(),
                    new PersistentSettlementSecurity.EquipmentChanged(new PersistentExactEquipment.Projection(value.revision(),value)))));
            var stock=resources.get(home.id());
            if(stock!=null)stock.read().ifPresent(read->{var clients=new HashSet<>(read.state().access().keySet());clients.addAll(read.state().pending().keySet());clients.addAll(read.state().closed().keySet());
                offerSecurityPeer(home.id(),new PersistentSettlementSecurity.StockChanged(read.state(),clients));});
            residentDirectory.tell(new FrontierV3ResidentOwners.SubscribeController(owner, residentPublications));
            if (stock != null && !home.residents().isEmpty()) {
                var activityOwner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ACTIVITY, home.id());
                var peers = new LinkedHashMap<SubjectId, ActorRef<PersistentResidentAuthority.Command>>();
                for (var person : home.residents()) peers.put(person.id(), residents.get(person.id()).authority());
                var seed = SettlementActivityState.fresh(activityOwner, peers.keySet(), bootstrap.ruleset().residentLife());
                var initialPeople = new LinkedHashMap<>(seed.people());
                for (var person : peers.keySet()) if (initialNutrition.containsKey(person)) initialPeople.put(person,
                        new SettlementActivityState.Person(initialNutrition.get(person), ResidentStarvation.NONE, Optional.empty(), 0, Optional.empty()));
                seed = new SettlementActivityState(activityOwner, 0, initialPeople, Optional.empty());
                var household = getContext().spawn(PersistentSettlementActivity.create(incarnation, seed,
                        Set.copyOf(io.farfrontier.palemirror.frontier.v3.model.seating.SeatPlace.authored(bootstrap, home.id(),
                                io.farfrontier.palemirror.frontier.v3.model.buildings.BuildingDefinition.ZoneUse.DINING)), bootstrap.ruleset().residentLife(), peers, stock.actor, homeStations.getOrDefault(home.id(), List.of()).stream()
                            .collect(java.util.stream.Collectors.toUnmodifiableMap(value -> value.owner.subject(), value -> value.actor)), activityPublications),
                        "household-" + key(home.id()));
                activities.put(home.id(), new ActivityHandle(activityOwner, household, stock)); getContext().watchWith(household, new Stopped(activityOwner));
                stock.state().ifPresent(value -> household.tell(new PersistentSettlementActivity.StockChanged(value)));
                homeStations.getOrDefault(home.id(), List.of()).forEach(value -> value.state().ifPresent(machine -> household.tell(new PersistentSettlementActivity.StationChanged(machine))));
                // Security's existing subscription forwards the same resident projections to local household owners.
            }
            var sponsor = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.SETTLEMENT_ECONOMY, home.id());
            var extraction = GrayboxQuarryPlan.producerSettlements(bootstrap).stream().anyMatch(value -> value.id().equals(home.id()));
            var economic = getContext().spawn(PersistentSettlementEconomy.create(incarnation,
                    SettlementEconomyState.fresh(sponsor, SettlementWorkPolicy.initial(home, bootstrap.ruleset().labour(), extraction)),
                    home.residents().stream().map(Resident::id).collect(java.util.stream.Collectors.toSet()), actor, stock.actor, economyPublications), "economy-" + key(home.id()));
            economies.put(home.id(), new EconomyHandle(sponsor, economic)); getContext().watchWith(economic, new Stopped(sponsor));
        }
        private void spawnCombat(GuardDuty duty) {
            if (!items.containsKey(duty.weapon())) throw new IllegalStateException("guard appointment references an unbound resource owner");
            var owner = new CanonicalOwnerId(bootstrap.worldId(), CanonicalOwnerId.Kind.COMBAT, duty.id());
            var resource = resources.get(duty.home());
            var stockPeers = resource == null ? Map.<CanonicalOwnerId, ActorRef<PersistentResourceStock.Command>>of() : Map.of(resource.owner, resource.actor);
            var actor = getContext().spawn(PersistentCombat.create(incarnation, owner, bootstrap.ruleset().melee(), bootstrap.ruleset().ranged(),
                    rules.combat(), equipmentPeers(duty.home()), stockPeers, encounters.get(duty.home()).actor, combatPublications), "combat-" + key(duty.id()));
            fightHomes.put(duty.id(), duty.home()); fights.put(duty.id(), new CombatHandle(owner, actor)); bindings.combat = Map.copyOf(fights); getContext().watchWith(actor, new Stopped(owner));
        }
        private static UUID key(SubjectId id) { return key(id.value()); }
        private static UUID key(String id) { return UUID.nameUUIDFromBytes(id.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    }
}
