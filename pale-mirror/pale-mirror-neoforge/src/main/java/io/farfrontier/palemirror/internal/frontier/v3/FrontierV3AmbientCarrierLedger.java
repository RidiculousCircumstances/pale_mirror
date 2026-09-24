package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.api.WorldId;
import io.farfrontier.palemirror.frontier.v3.model.FrontierDomainRelationships;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Bounded inactive-body evidence; canonical actors and rosters remain domain-owned. */
final class FrontierV3AmbientCarrierLedger extends SavedData {
    private static final String NAME = "pale_mirror_frontier_v3_ambient_carriers";
    private static final int FORMAT = 5, MAX_CARRIERS = 4_096;
    private final Map<SubjectId, Carrier> carriers;
    private final Map<SubjectId, FrontierV3ActorAdoption> pendingAdoptions = new LinkedHashMap<>();
    private final Map<SubjectId, FrontierV3ActorHandoff> pendingHandoffs = new LinkedHashMap<>();
    /** Separately bounded lifetime markers; successful save never makes an actor fresh again. */
    private final Map<SubjectId, FrontierV3ActorFirstAdmission> firstAdmissions = new LinkedHashMap<>();
    private final Map<SubjectId, FrontierV3SceneDeparture> departures = new LinkedHashMap<>();
    private final Map<SubjectId, FrontierV3SceneDeparture> departureConflicts = new LinkedHashMap<>();
    private final Map<SubjectId, FrontierV3AmbientDeparture> ambientDepartures = new LinkedHashMap<>();
    private final Map<SubjectId, FrontierV3AmbientDeparture> ambientDepartureConflicts = new LinkedHashMap<>();
    private FrontierV3AmbientCarrierLedger() { this(new LinkedHashMap<>()); }
    private FrontierV3AmbientCarrierLedger(Map<SubjectId, Carrier> carriers) { this.carriers = carriers; }
    static FrontierV3AmbientCarrierLedger emptyForTest() { return new FrontierV3AmbientCarrierLedger(); }
    java.util.Optional<FrontierV3ActorFirstAdmission> firstAdmission(SubjectId actor) {
        return java.util.Optional.ofNullable(firstAdmissions.get(actor));
    }
    List<FrontierV3ActorFirstAdmission> firstAdmissions() {
        return firstAdmissions.values().stream().sorted(Comparator.comparing(value -> value.identity().actorId())).toList();
    }
    /** Current execution must match the retained first-admission, adoption and handoff owner. */
    boolean permitsRecordedOwner(FrontierV3ActorOwnerBinding observed) {
        var handoff = pendingHandoffs.get(observed.declaration().actorId());
        if (handoff != null && !handoff.currentBinding().equals(observed)) return false;
        var adoption = pendingAdoptions.get(observed.declaration().actorId());
        if (handoff == null && adoption != null && !adoption.matches(observed)) return false;
        var first = firstAdmissions.get(observed.declaration().actorId());
        if (first == null) return true; // Legacy recognition is not authorization for a fresh creation.
        if (!first.identity().matches(observed.declaration()) || first.phase() == FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED) return false;
        if (first.phase() == FrontierV3ActorFirstAdmission.Phase.ESTABLISHED) return true;
        return observed.equals(handoff == null ? first.attempt().orElseThrow() : handoff.currentBinding());
    }
    /** Called only by explicit initialization/birth issuance, never an absence-based admission fallback. */
    boolean registerFirstAdmission(FrontierV3ActorFirstAdmission permit) {
        var actor = permit.identity().actorId();
        if (permit.phase() != FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED || carriers.containsKey(actor)
                || pendingAdoptions.containsKey(actor) || pendingHandoffs.containsKey(actor)
                || departures.containsKey(actor) || ambientDepartures.containsKey(actor) || hasDepartureConflict(actor)) return false;
        var previous = firstAdmissions.get(actor);
        if (previous != null) return previous.equals(permit);
        var id = permit.identity().entityId();
        if (firstAdmissions.size() >= MAX_CARRIERS
                || firstAdmissions.values().stream().anyMatch(value -> value.identity().entityId().equals(id))
                || carriers.values().stream().anyMatch(value -> value.identity().entityId().equals(id))
                || pendingAdoptions.values().stream().anyMatch(value -> value.admitted().entityId().equals(id))
                || pendingHandoffs.values().stream().anyMatch(value -> value.current().entityId().equals(id))) return false;
        firstAdmissions.put(actor, permit); setDirty(); return true;
    }
    boolean beginFirstAdmission(FrontierV3ActorOwnerBinding target) {
        var actor = target.declaration().actorId(); var permit = firstAdmissions.get(actor);
        if (permit == null || permit.phase() != FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                || inventorySize() >= MAX_CARRIERS
                || carriers.containsKey(actor) || pendingAdoptions.containsKey(actor) || pendingHandoffs.containsKey(actor)
                || departures.containsKey(actor) || ambientDepartures.containsKey(actor) || hasDepartureConflict(actor)) return false;
        final FrontierV3ActorFirstAdmission pending;
        try { pending = permit.begin(target); } catch (IllegalArgumentException invalid) { return false; }
        firstAdmissions.put(actor, pending); setDirty(); return true;
    }
    /** Startup reconciliation only: canonical birth was not published and no creation ever began. */
    boolean retireUnbornPermission(io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState recovered,
                                  FrontierV3ActorFirstAdmission expected) {
        var actor = expected.identity().actorId();
        if (expected.phase() != FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                || !expected.equals(firstAdmissions.get(actor)) || recovered.actorLocations().containsKey(actor)
                || !expected.identity().entityId().equals(io.farfrontier.palemirror.frontier.v3.model.SceneLease
                    .deterministicEntityId(recovered.bootstrap().worldId(), actor))
                || carriers.containsKey(actor) || pendingAdoptions.containsKey(actor) || pendingHandoffs.containsKey(actor)
                || departures.containsKey(actor) || ambientDepartures.containsKey(actor) || hasDepartureConflict(actor)) return false;
        firstAdmissions.remove(actor); setDirty(); return true;
    }
    boolean rejectUncreatedFirstAdmission(FrontierV3ActorFirstAdmission expected) {
        var actor = expected.identity().actorId();
        if (expected.phase() != FrontierV3ActorFirstAdmission.Phase.PENDING || !expected.equals(firstAdmissions.get(actor))
                || carriers.containsKey(actor) || pendingAdoptions.containsKey(actor) || pendingHandoffs.containsKey(actor)
                || departures.containsKey(actor) || ambientDepartures.containsKey(actor) || hasDepartureConflict(actor)) return false;
        firstAdmissions.put(actor, expected.rejectedBeforeCreation(expected.attempt().orElseThrow())); setDirty(); return true;
    }
    boolean acknowledgeFirstAdmission(FrontierV3ActorFirstAdmission expected, FrontierV3ActorOwnerBinding saved) {
        var actor = expected.identity().actorId();
        if (expected.phase() != FrontierV3ActorFirstAdmission.Phase.PENDING || !expected.equals(firstAdmissions.get(actor))
                || !expected.attempt().orElseThrow().equals(saved) || pendingHandoffs.containsKey(actor)
                || carriers.containsKey(actor) || hasDepartureConflict(actor)) return false;
        firstAdmissions.put(actor, expected.saved(saved)); setDirty(); return true;
    }
    /**
     * Save the same Minecraft-owned SavedData atomically. This protects the file
     * publication itself; it does not claim atomicity with canonical WAL or entity
     * region saves. In particular callers must not flush a mixed ledger early and
     * thereby durably erase an adoption whose new body has not been saved yet.
     */
    @Override public void save(java.io.File file, HolderLookup.Provider registries) {
        if (!isDirty()) return;
        java.nio.file.Path target = file.toPath();
        java.nio.file.Path staged = null;
        try {
            var root = new CompoundTag();
            root.put("data", save(new CompoundTag(), registries));
            net.minecraft.nbt.NbtUtils.addCurrentDataVersion(root);
            java.nio.file.Files.createDirectories(target.getParent());
            staged = java.nio.file.Files.createTempFile(target.getParent(), ".ambient-carriers-", ".tmp");
            net.minecraft.nbt.NbtIo.writeCompressed(root, staged);
            try (var channel = java.nio.channels.FileChannel.open(staged, java.nio.file.StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            java.nio.file.Files.move(staged, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            staged = null;
            try (var directory = java.nio.channels.FileChannel.open(target.getParent(), java.nio.file.StandardOpenOption.READ)) {
                directory.force(true);
            }
            setDirty(false);
        } catch (java.io.IOException failure) {
            // Do not turn a failed write into a clean in-memory ledger. Propagate
            // persistence failure so the owning save boundary cannot claim success.
            throw new java.io.UncheckedIOException("unable to atomically persist ambient carrier ledger", failure);
        } finally {
            if (staged != null) {
                try { java.nio.file.Files.deleteIfExists(staged); }
                catch (java.io.IOException cleanupFailure) { /* original failure remains authoritative */ }
            }
        }
    }
    static FrontierV3AmbientCarrierLedger get(ServerLevel level, WorldId worldId) {
        return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(FrontierV3AmbientCarrierLedger::new, FrontierV3AmbientCarrierLedger::load,
                DataFixTypes.SAVED_DATA_COMMAND_STORAGE), fileName(worldId));
    }
    private static String fileName(WorldId worldId) {
        return NAME + "_" + Base64.getUrlEncoder().withoutPadding().encodeToString(worldId.value().getBytes(StandardCharsets.UTF_8));
    }
    void persist(ServerLevel level, WorldId worldId) {
        if (get(level, worldId) != this) throw new IllegalArgumentException("foreign actor carrier ledger");
        save(storageFile(level, worldId).toFile(), level.registryAccess());
    }
    static java.nio.file.Path storageFile(ServerLevel level, WorldId worldId) {
        var dimension = net.minecraft.world.level.dimension.DimensionType.getStorageFolder(level.dimension(),
                level.getServer().getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT));
        return dimension.resolve("data").resolve(fileName(worldId) + ".dat");
    }
    Reconciliation reconciliation(FrontierV3ActorCarrierComposition.Declaration live) {
        if (hasDepartureConflict(live.actorId())) return Reconciliation.DEPARTURE_CONFLICT;
        Carrier carrier = carriers.get(live.actorId());
        if (carrier == null) return Reconciliation.NO_FENCED_CARRIER;
        if (!carrier.identity.entityId().equals(live.entityId())) return Reconciliation.UUID_MISMATCH;
        if (carrier.identity.kind() != live.kind()) return Reconciliation.KIND_MISMATCH;
        if (live.representation() != FrontierV3ActorCarrierComposition.Representation.LIVE_BODY) return Reconciliation.REPRESENTATION_MISMATCH;
        long predecessor = live.owner() == FrontierV3ActorCarrierComposition.Owner.SCENE_LEASE ? carrier.physicalRevision : carrier.ambientRevision;
        return live.authorityRevision() <= predecessor ? Reconciliation.STALE_REVISION : Reconciliation.READY;
    }
    /** Reject a live exact body plus a retained inactive carrier before either custody changes. */
    Reconciliation reconciliation(FrontierV3ActorCarrierComposition.Declaration live, boolean liveBodyPresent) {
        Reconciliation result = reconciliation(live);
        return liveBodyPresent && result != Reconciliation.NO_FENCED_CARRIER
                ? Reconciliation.CONCURRENT_CUSTODY : result;
    }
    boolean canFence(FrontierV3ActorCarrierComposition.Declaration inactive, long physicalRevision, long ambientRevision) {
        if (inactive.representation() != FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER || physicalRevision < 1L || ambientRevision < 0L
                || hasDepartureConflict(inactive.actorId()) || carriers.containsKey(inactive.actorId())) return false;
        var adoption = pendingAdoptions.get(inactive.actorId());
        var handoff = pendingHandoffs.get(inactive.actorId());
        var first = firstAdmissions.get(inactive.actorId());
        if (first != null && (!first.identity().matches(inactive) || first.phase() == FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                || first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING && handoff == null
                    && !first.attempt().orElseThrow().declaration().inactiveCarrier().equals(inactive))) return false;
        if (handoff != null && !handoff.current().inactiveCarrier().equals(inactive)) return false;
        // The caller has validated the current canonical owner. A lawful same-body
        // successor can have another owner/revision, but cannot change its physical
        // generation, UUID or kind. This fence supersedes only that exact body.
        if (adoption != null && (!adoption.admitted().entityId().equals(inactive.entityId())
                || adoption.admitted().kind() != inactive.kind()
                || adoption.admitted().epoch() != inactive.epoch())) return false;
        if (adoption == null && handoff == null
                && (first == null || first.phase() != FrontierV3ActorFirstAdmission.Phase.PENDING)
                && inventorySize() >= MAX_CARRIERS) return false;
        return carriers.values().stream().noneMatch(value -> value.identity.entityId().equals(inactive.entityId()))
                && pendingAdoptions.values().stream().noneMatch(value -> !value.admitted().actorId().equals(inactive.actorId())
                    && value.admitted().entityId().equals(inactive.entityId()))
                && pendingHandoffs.values().stream().noneMatch(value -> !value.current().actorId().equals(inactive.actorId())
                    && value.current().entityId().equals(inactive.entityId()));
    }
    boolean fence(FrontierV3ActorCarrierComposition.Declaration inactive, long physicalRevision, long ambientRevision) {
        if (hasDepartureConflict(inactive.actorId())) return false;
        Carrier next = new Carrier(inactive, physicalRevision, ambientRevision);
        Carrier previous = carriers.get(inactive.actorId());
        if (previous != null) return previous.equals(next);
        if (!canFence(inactive, physicalRevision, ambientRevision)) return false;
        carriers.put(inactive.actorId(), next);
        var first = firstAdmissions.get(inactive.actorId());
        if (first != null && first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING)
            firstAdmissions.put(inactive.actorId(), first.transferred(inactive));
        pendingAdoptions.remove(inactive.actorId());
        pendingHandoffs.remove(inactive.actorId());
        setDirty(); return true;
    }
    boolean matchesCarrier(FrontierV3ActorCarrierComposition.Declaration inactive, long physicalRevision, long ambientRevision) {
        return new Carrier(inactive, physicalRevision, ambientRevision).equals(carriers.get(inactive.actorId()));
    }
    boolean hasCarrier(SubjectId actorId) { return carriers.containsKey(actorId); }
    /** Historical body cleanup uses the fence's own epoch, not a newer ambient lease revision. */
    boolean fencesBody(FrontierV3ActorCarrierComposition.Declaration live) {
        var carrier = carriers.get(live.actorId());
        return live.representation() == FrontierV3ActorCarrierComposition.Representation.LIVE_BODY
                && !hasDepartureConflict(live.actorId()) && carrier != null
                && carrier.identity().equals(live.inactiveCarrier())
                && carrier.physicalRevision() == live.authorityRevision();
    }
    /** Validate the complete survivor set before installing any release fence. */
    boolean canFenceAll(List<Carrier> requested) {
        var actors = new java.util.HashSet<SubjectId>();
        var entities = new java.util.HashSet<java.util.UUID>();
        int projectedSize = inventorySize();
        for (Carrier value : requested) {
            var actor = value.identity().actorId();
            if (!actors.add(actor) || !entities.add(value.identity().entityId()) || hasDepartureConflict(actor)) return false;
            if (matchesCarrier(value.identity(), value.physicalRevision(), value.ambientRevision())) continue;
            if (!canFence(value.identity(), value.physicalRevision(), value.ambientRevision())) return false;
            projectedSize++;
            if (pendingAdoptions.containsKey(actor)) projectedSize--;
            if (pendingHandoffs.containsKey(actor)) projectedSize--;
            var first = firstAdmissions.get(actor);
            if (first != null && first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING) projectedSize--;
        }
        return projectedSize <= MAX_CARRIERS;
    }

    boolean fenceAll(List<Carrier> requested) {
        if (!canFenceAll(requested)) return false;
        // Server-thread-owned map: the preflight and mutation cannot interleave.
        // Capacity-releasing transfers go first so a valid complete set cannot
        // transiently exceed the inventory bound because of member order.
        var ordered = requested.stream().sorted(java.util.Comparator.comparingInt(value -> {
            var actor = value.identity().actorId();
            return (pendingAdoptions.containsKey(actor) ? -1 : 0)
                    + (pendingHandoffs.containsKey(actor) ? -1 : 0)
                    + (firstAdmissions.containsKey(actor)
                        && firstAdmissions.get(actor).phase() == FrontierV3ActorFirstAdmission.Phase.PENDING ? -1 : 0);
        })).toList();
        for (Carrier value : ordered) {
            if (!fence(value.identity(), value.physicalRevision(), value.ambientRevision()))
                throw new IllegalStateException("validated scene release fence changed during publication");
        }
        return true;
    }
    /** A receipt is evidence only; recording it does not install an inactive carrier. */
    boolean recordDeparture(FrontierV3SceneDeparture departure) {
        SubjectId actor = departure.carrier().identity().actorId();
        if (ambientDepartures.containsKey(actor)) return false;
        var previous = departures.get(actor);
        if (previous != null) {
            if (!previous.equals(departure) && departureConflicts.putIfAbsent(actor, departure) == null) setDirty();
            return previous.equals(departure) && !hasDepartureConflict(actor);
        }
        if (departures.size() >= MAX_CARRIERS) return false;
        if (departures.values().stream().anyMatch(value -> value.carrier().identity().entityId().equals(departure.carrier().identity().entityId()))) return false;
        departures.put(actor, departure);
        setDirty();
        return true;
    }
    java.util.Optional<FrontierV3SceneDeparture> departure(SubjectId actor) {
        return java.util.Optional.ofNullable(departures.get(actor));
    }
    boolean recordAmbientDeparture(FrontierV3AmbientDeparture receipt) {
        SubjectId actor = receipt.carrier().identity().actorId();
        var previous = ambientDepartures.get(actor);
        if (previous != null) {
            if (!previous.equals(receipt) && ambientDepartureConflicts.putIfAbsent(actor, receipt) == null) setDirty();
            return previous.equals(receipt) && !hasDepartureConflict(actor);
        }
        if (ambientDepartures.size() >= MAX_CARRIERS || departures.containsKey(actor)
                || ambientDepartures.values().stream().anyMatch(value -> value.carrier().identity().entityId()
                    .equals(receipt.carrier().identity().entityId()))) return false;
        ambientDepartures.put(actor, receipt); setDirty(); return true;
    }
    java.util.Optional<FrontierV3AmbientDeparture> ambientDeparture(SubjectId actor) {
        return java.util.Optional.ofNullable(ambientDepartures.get(actor));
    }
    boolean resumeAmbientDeparture(FrontierV3AmbientDeparture receipt) {
        SubjectId actor = receipt.carrier().identity().actorId();
        if (hasDepartureConflict(actor) || !receipt.equals(ambientDepartures.get(actor))) return false;
        Carrier fenced = carriers.get(actor);
        if (fenced != null && !fenced.equals(receipt.carrier())) return false;
        carriers.remove(actor); forgetDeparture(actor); return true;
    }
    boolean hasDepartureConflict(SubjectId actor) {
        return departureConflicts.containsKey(actor) || ambientDepartureConflicts.containsKey(actor);
    }
    boolean retireDeadActor(io.farfrontier.palemirror.frontier.v3.model.FrontierWorldState state, SubjectId actor) {
        var location = state.actorLocations().get(actor);
        if (location == null || location.condition().status() != io.farfrontier.palemirror.frontier.v3.model.ActorLifeStatus.DEAD
                || state.fencedRecovery().current().containsKey(
                        io.farfrontier.palemirror.frontier.v3.model.FrontierSceneLeaseStateSupport.bodyRecoveryBindingId(actor))) return false;
        if (carriers.remove(actor) != null) setDirty();
        if (pendingAdoptions.remove(actor) != null) setDirty();
        if (pendingHandoffs.remove(actor) != null) setDirty();
        if (firstAdmissions.remove(actor) != null) setDirty();
        forgetDeparture(actor);
        return true;
    }
    /** Explicit resolved cleanup; mere reappearance must not discard contradictory evidence. */
    void forgetDeparture(SubjectId actor) {
        boolean changed = departures.remove(actor) != null;
        changed |= departureConflicts.remove(actor) != null;
        changed |= ambientDepartures.remove(actor) != null;
        changed |= ambientDepartureConflicts.remove(actor) != null;
        if (changed) setDirty();
    }
    /** Withdraw only this exact provisional fence when the same scene body returns before release. */
    boolean resumeDeparture(FrontierV3SceneDeparture receipt) {
        SubjectId actor = receipt.carrier().identity().actorId();
        if (hasDepartureConflict(actor) || !receipt.equals(departures.get(actor))) return false;
        Carrier fenced = carriers.get(actor);
        if (fenced != null && !fenced.equals(receipt.carrier())) return false;
        carriers.remove(actor);
        forgetDeparture(actor);
        return true;
    }
    long reconstructionEpoch(SubjectId actorId) { Carrier carrier = carriers.get(actorId); if (carrier == null) throw new IllegalStateException("missing v3 ambient carrier"); return Math.addExact(carrier.identity.epoch(), 1L); }
    boolean adopt(FrontierV3ActorOwnerBinding binding) {
        var live = binding.declaration();
        var first = firstAdmissions.get(live.actorId());
        if (first != null && (first.phase() != FrontierV3ActorFirstAdmission.Phase.ESTABLISHED
                || !first.identity().matches(live))) return false;
        if (reconciliation(live) != Reconciliation.READY || pendingAdoptions.containsKey(live.actorId())
                || pendingHandoffs.containsKey(live.actorId())) return false;
        final FrontierV3ActorAdoption pending;
        try { pending = new FrontierV3ActorAdoption(carriers.get(live.actorId()), binding); }
        catch (IllegalArgumentException invalid) { return false; }
        // Changing representation is not confirmation of an entity-region save.
        // Retain both exact endpoints until the save observer or a superseding
        // physical fence resolves the transfer; this is not inactive custody.
        pendingAdoptions.put(live.actorId(), pending);
        carriers.remove(live.actorId()); forgetDeparture(live.actorId()); setDirty(); return true;
    }
    java.util.Optional<FrontierV3ActorAdoption> pendingAdoption(SubjectId actor) {
        return java.util.Optional.ofNullable(pendingAdoptions.get(actor));
    }
    /** Only a synchronous, explicit no-admission result may call this, never absence after restart. */
    boolean rejectUncreatedAdoption(FrontierV3ActorAdoption expected) {
        var actor = expected.admitted().actorId();
        if (!expected.equals(pendingAdoptions.get(actor)) || carriers.containsKey(actor) || pendingHandoffs.containsKey(actor)
                || hasDepartureConflict(actor) || departures.containsKey(actor) || ambientDepartures.containsKey(actor)) return false;
        carriers.put(actor, expected.predecessor()); pendingAdoptions.remove(actor); setDirty(); return true;
    }
    List<FrontierV3ActorAdoption> pendingAdoptions() {
        return pendingAdoptions.values().stream().sorted(Comparator.comparing(value -> value.admitted().actorId())).toList();
    }
    /** Caller must supply current successful entity-write + synchronization evidence. */
    boolean acknowledgeAdoption(FrontierV3ActorAdoption expected,
                                FrontierV3ActorOwnerBinding binding) {
        var saved = binding.declaration();
        if (!expected.matches(binding) || hasDepartureConflict(saved.actorId()) || pendingHandoffs.containsKey(saved.actorId())
                || !expected.equals(pendingAdoptions.get(saved.actorId()))) return false;
        pendingAdoptions.remove(saved.actorId()); setDirty(); return true;
    }
    private int inventorySize() {
        return carriers.size() + pendingAdoptions.size() + pendingHandoffs.size()
                + (int) firstAdmissions.values().stream().filter(value -> value.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING).count();
    }
    java.util.Optional<FrontierV3ActorHandoff> pendingHandoff(SubjectId actor) {
        return java.util.Optional.ofNullable(pendingHandoffs.get(actor));
    }
    List<FrontierV3ActorHandoff> pendingHandoffs() {
        return pendingHandoffs.values().stream().sorted(Comparator.comparing(value -> value.current().actorId())).toList();
    }
    /** Caller validates the canonical source/target owners before this durable physical preparation. */
    boolean prepareHandoff(FrontierV3ActorOwnerBinding source, FrontierV3ActorOwnerBinding target) {
        var from = source.declaration();
        var actor = from.actorId();
        if (carriers.containsKey(actor) || hasDepartureConflict(actor) || departures.containsKey(actor)
                || ambientDepartures.containsKey(actor)) return false;
        var previous = pendingHandoffs.get(actor);
        var adoption = pendingAdoptions.get(actor);
        var first = firstAdmissions.get(actor);
        if (first != null && (!first.identity().matches(from) || first.phase() == FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                || first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING && previous == null
                    && !first.attempt().orElseThrow().equals(source))) return false;
        if (previous == null && (inventorySize() >= MAX_CARRIERS || adoption != null && !adoption.matches(source))) return false;
        if (carriers.values().stream().anyMatch(value -> value.identity().entityId().equals(from.entityId()))
                || pendingAdoptions.values().stream().anyMatch(value -> !value.admitted().actorId().equals(actor)
                    && value.admitted().entityId().equals(from.entityId()))
                || pendingHandoffs.values().stream().anyMatch(value -> !value.current().actorId().equals(actor)
                    && value.current().entityId().equals(from.entityId()))) return false;
        final FrontierV3ActorHandoff next;
        try { next = previous == null ? FrontierV3ActorHandoff.begin(source, target) : previous.extend(source, target); }
        catch (IllegalArgumentException invalid) { return false; }
        if (!next.equals(previous)) { pendingHandoffs.put(actor, next); setDirty(); }
        return true;
    }
    /** Exact current entity-save acknowledgement, not just a successful in-memory stamp. */
    boolean acknowledgeHandoff(FrontierV3ActorHandoff expected,
                                FrontierV3ActorCarrierComposition.Declaration saved) {
        var actor = saved.actorId();
        if (!expected.current().equals(saved) || !expected.equals(pendingHandoffs.get(actor))
                || hasDepartureConflict(actor)) return false;
        var adoption = pendingAdoptions.get(actor);
        if (adoption != null && !expected.bindings().getFirst().equals(adoption.admittedBinding())) return false;
        var first = firstAdmissions.get(actor);
        if (first != null && first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING) {
            if (!expected.bindings().getFirst().equals(first.attempt().orElseThrow())) return false;
            firstAdmissions.put(actor, first.transferred(saved));
        }
        pendingHandoffs.remove(actor); pendingAdoptions.remove(actor); setDirty(); return true;
    }
    int inactiveCount() { return carriers.size(); }
    List<FrontierDomainRelationships.CarrierEvidence> relationshipEvidence() {
        return carriers.values().stream().sorted(Comparator.comparing(value -> value.identity.actorId().value())).map(value ->
                new FrontierDomainRelationships.CarrierEvidence(value.identity.actorId(), "carrier:" + value.identity.entityId(), "carrier-revision:" + value.physicalRevision)).toList();
    }
    static FrontierV3AmbientCarrierLedger load(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.getInt("format") != FORMAT) throw new IllegalStateException("incompatible v3 ambient carrier ledger");
        ListTag values = inventory(tag, "carriers");
        Map<SubjectId, Carrier> restored = new LinkedHashMap<>();
        for (Tag raw : values) {
            Carrier carrier = Carrier.load((CompoundTag) raw);
            if (restored.putIfAbsent(carrier.identity.actorId(), carrier) != null
                    || restored.values().stream().anyMatch(value -> !value.identity.actorId().equals(carrier.identity.actorId())
                    && value.identity.entityId().equals(carrier.identity.entityId()))) {
                throw new IllegalStateException("duplicate v3 ambient carrier evidence");
            }
        }
        ListTag departures = inventory(tag, "departures");
        var ledger = new FrontierV3AmbientCarrierLedger(restored);
        // Earlier format5 files did not retain these transfers. Missing history
        // stays missing: it is never manufactured from a current body or lease.
        if (tag.contains("pendingAdoptions")) {
            for (Tag raw : inventory(tag, "pendingAdoptions")) {
                var pending = FrontierV3ActorAdoption.load((CompoundTag) raw);
                var identity = pending.admitted();
                if (ledger.carriers.containsKey(identity.actorId())
                        || ledger.carriers.values().stream().anyMatch(value -> value.identity().entityId().equals(identity.entityId()))
                        || ledger.pendingAdoptions.values().stream().anyMatch(value -> value.admitted().entityId().equals(identity.entityId()))
                        || ledger.pendingAdoptions.putIfAbsent(identity.actorId(), pending) != null
                        || ledger.carriers.size() + ledger.pendingAdoptions.size() > MAX_CARRIERS) {
                    throw new IllegalStateException("duplicate or overflowing actor adoption evidence");
                }
            }
        }
        if (tag.contains("pendingHandoffs")) {
            for (Tag raw : inventory(tag, "pendingHandoffs")) {
                var handoff = FrontierV3ActorHandoff.load((CompoundTag) raw);
                var identity = handoff.current();
                var adoption = ledger.pendingAdoptions.get(identity.actorId());
                if (ledger.carriers.containsKey(identity.actorId())
                        || ledger.carriers.values().stream().anyMatch(value -> value.identity().entityId().equals(identity.entityId()))
                        || ledger.pendingAdoptions.values().stream().anyMatch(value -> !value.admitted().actorId().equals(identity.actorId())
                            && value.admitted().entityId().equals(identity.entityId()))
                        || adoption != null && !handoff.bindings().getFirst().equals(adoption.admittedBinding())
                        || ledger.pendingHandoffs.values().stream().anyMatch(value -> value.current().entityId().equals(identity.entityId()))
                        || ledger.pendingHandoffs.putIfAbsent(identity.actorId(), handoff) != null
                        || ledger.inventorySize() > MAX_CARRIERS) throw new IllegalStateException("invalid actor handoff custody inventory");
            }
        }
        if (tag.contains("firstAdmissions")) {
            for (Tag raw : inventory(tag, "firstAdmissions")) {
                var first = FrontierV3ActorFirstAdmission.load((CompoundTag) raw);
                var actor = first.identity().actorId();
                if (ledger.firstAdmissions.putIfAbsent(actor, first) != null
                        || ledger.inventorySize() > MAX_CARRIERS
                        || ledger.firstAdmissions.values().stream().anyMatch(value -> !value.identity().actorId().equals(actor)
                            && value.identity().entityId().equals(first.identity().entityId()))
                        || ledger.carriers.values().stream().anyMatch(value -> !value.identity().actorId().equals(actor)
                            && value.identity().entityId().equals(first.identity().entityId()))
                        || ledger.pendingAdoptions.values().stream().anyMatch(value -> !value.admitted().actorId().equals(actor)
                            && value.admitted().entityId().equals(first.identity().entityId()))
                        || ledger.pendingHandoffs.values().stream().anyMatch(value -> !value.current().actorId().equals(actor)
                            && value.current().entityId().equals(first.identity().entityId())))
                    throw new IllegalStateException("duplicate first-admission identity");
                var carrier = ledger.carriers.get(actor); var adoption = ledger.pendingAdoptions.get(actor); var handoff = ledger.pendingHandoffs.get(actor);
                if (carrier != null && (!first.identity().matches(carrier.identity()) || first.phase() != FrontierV3ActorFirstAdmission.Phase.ESTABLISHED)
                        || adoption != null && (!first.identity().matches(adoption.admitted()) || first.phase() != FrontierV3ActorFirstAdmission.Phase.ESTABLISHED)
                        || handoff != null && (!first.identity().matches(handoff.current())
                            || first.phase() == FrontierV3ActorFirstAdmission.Phase.NEVER_CREATED
                            || first.phase() == FrontierV3ActorFirstAdmission.Phase.PENDING
                                && !first.attempt().orElseThrow().equals(handoff.bindings().getFirst())))
                    throw new IllegalStateException("first-admission history contradicts current custody");
            }
        }
        for (Tag raw : departures) {
            var departure = FrontierV3SceneDeparture.load((CompoundTag) raw);
            if (ledger.departures.containsKey(departure.carrier().identity().actorId()) || !ledger.recordDeparture(departure)) {
                throw new IllegalStateException("duplicate scene departure evidence");
            }
        }
        for (Tag raw : inventory(tag, "departureConflicts")) {
            var conflict = FrontierV3SceneDeparture.load((CompoundTag) raw);
            var actor = conflict.carrier().identity().actorId();
            var first = ledger.departures.get(actor);
            if (first == null || first.equals(conflict) || ledger.departureConflicts.putIfAbsent(actor, conflict) != null)
                throw new IllegalStateException("invalid scene departure conflict evidence");
        }
        // Format5 worlds predating ambient witnesses have no such observations. Absence is
        // preserved as absence, never upgraded into proof that an actor left safely.
        if (tag.contains("ambientDepartures")) {
            for (Tag raw : inventory(tag, "ambientDepartures")) {
                var receipt = FrontierV3AmbientDeparture.load((CompoundTag) raw);
                if (ledger.ambientDepartures.containsKey(receipt.carrier().identity().actorId())
                        || !ledger.recordAmbientDeparture(receipt)) throw new IllegalStateException("duplicate ambient departure evidence");
            }
        }
        if (tag.contains("ambientDepartureConflicts")) {
            for (Tag raw : inventory(tag, "ambientDepartureConflicts")) {
                var receipt = FrontierV3AmbientDeparture.load((CompoundTag) raw);
                var actor = receipt.carrier().identity().actorId();
                var first = ledger.ambientDepartures.get(actor);
                if (first == null || first.equals(receipt) || ledger.ambientDepartureConflicts.putIfAbsent(actor, receipt) != null)
                    throw new IllegalStateException("invalid ambient departure conflict evidence");
            }
        }
        ledger.setDirty(false);
        return ledger;
    }
    private static ListTag inventory(CompoundTag tag, String key) {
        if (!(tag.get(key) instanceof ListTag rows) || (!rows.isEmpty() && rows.getElementType() != Tag.TAG_COMPOUND)
                || rows.size() > MAX_CARRIERS) throw new IllegalStateException("invalid carrier inventory: " + key);
        return rows;
    }
    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("format", FORMAT); ListTag values = new ListTag();
        carriers.values().stream().sorted(Comparator.comparing(value -> value.identity.actorId().value())).forEach(value -> values.add(value.save()));
        tag.put("carriers", values);
        var adoptions = new ListTag();
        pendingAdoptions().forEach(value -> adoptions.add(value.save()));
        tag.put("pendingAdoptions", adoptions);
        var handoffs = new ListTag();
        pendingHandoffs().forEach(value -> handoffs.add(value.save()));
        tag.put("pendingHandoffs", handoffs);
        var first = new ListTag(); firstAdmissions().forEach(value -> first.add(value.save())); tag.put("firstAdmissions", first);
        ListTag departureTags = new ListTag();
        departures.values().stream().sorted(Comparator.comparing(value -> value.carrier().identity().actorId()))
                .forEach(value -> departureTags.add(value.save()));
        tag.put("departures", departureTags);
        ListTag conflicts = new ListTag();
        departureConflicts.values().stream().sorted(Comparator.comparing(value -> value.carrier().identity().actorId()))
                .forEach(value -> conflicts.add(value.save()));
        tag.put("departureConflicts", conflicts);
        var ambient = new ListTag();
        ambientDepartures.values().stream().sorted(Comparator.comparing(value -> value.carrier().identity().actorId()))
                .forEach(value -> ambient.add(value.save()));
        tag.put("ambientDepartures", ambient);
        var ambientConflicts = new ListTag();
        ambientDepartureConflicts.values().stream().sorted(Comparator.comparing(value -> value.carrier().identity().actorId()))
                .forEach(value -> ambientConflicts.add(value.save()));
        tag.put("ambientDepartureConflicts", ambientConflicts);
        return tag;
    }
    enum Reconciliation {
        NO_FENCED_CARRIER, READY, UUID_MISMATCH, KIND_MISMATCH, REPRESENTATION_MISMATCH,
        STALE_REVISION, CONCURRENT_CUSTODY, DEPARTURE_CONFLICT
    }
    record Carrier(FrontierV3ActorCarrierComposition.Declaration identity, long physicalRevision, long ambientRevision) {
        Carrier { if (identity.representation() != FrontierV3ActorCarrierComposition.Representation.INACTIVE_CARRIER || physicalRevision < 1L || ambientRevision < 0L) throw new IllegalArgumentException("invalid ambient carrier evidence"); }
        CompoundTag save() {
            CompoundTag tag = new CompoundTag(); tag.putString("actor", identity.actorId().value()); tag.putUUID("uuid", identity.entityId());
            tag.putString("kind", identity.kind().name()); tag.putString("owner", identity.owner().name());
            tag.putString("representation", identity.representation().name()); tag.putLong("revision", physicalRevision);
            tag.putLong("ambientRevision", ambientRevision); tag.putLong("epoch", identity.epoch()); return tag;
        }
        static Carrier load(CompoundTag tag) {
            if (!tag.contains("actor", Tag.TAG_STRING) || !tag.hasUUID("uuid") || !tag.contains("kind", Tag.TAG_STRING)
                    || !tag.contains("owner", Tag.TAG_STRING) || !tag.contains("representation", Tag.TAG_STRING)
                    || !tag.contains("revision", Tag.TAG_LONG) || !tag.contains("ambientRevision", Tag.TAG_LONG)
                    || !tag.contains("epoch", Tag.TAG_LONG)) throw new IllegalStateException("incomplete v3 ambient carrier evidence");
            try { return new Carrier(new FrontierV3ActorCarrierComposition.Declaration(new SubjectId(tag.getString("actor")),
                    FrontierV3ActorCarrierComposition.ActorKind.valueOf(tag.getString("kind")), FrontierV3ActorCarrierComposition.Owner.valueOf(tag.getString("owner")),
                    tag.getUUID("uuid"), FrontierV3ActorCarrierComposition.Representation.valueOf(tag.getString("representation")),
                    tag.getLong("revision"), tag.getLong("epoch")), tag.getLong("revision"), tag.getLong("ambientRevision")); }
            catch (IllegalArgumentException invalid) { throw new IllegalStateException("invalid v3 ambient carrier declaration", invalid); }
        }
    }
}
