package io.farfrontier.palemirror.frontier.v3.persistence;

import io.farfrontier.palemirror.frontier.v3.model.*;

import io.farfrontier.palemirror.frontier.v3.api.FrontierPayload;
import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.kernel.PayloadCodec;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Payload codec registry fragment for the resource-site COLD process. */
final class ResourceSitePayloadCodecs {
    private ResourceSitePayloadCodecs() { }
    static PayloadCodec growthAdvanced() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_growth_advanced"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSiteGrowthAdvanced advanced = (ResourceSiteGrowthAdvanced) payload;
                byte[] site = advanced.siteId().value().getBytes(StandardCharsets.UTF_8);
                if (site.length == 0 || site.length > 255) throw new IllegalArgumentException("resource-site id encoding is invalid");
                return ByteBuffer.allocate(1 + site.length + Long.BYTES + Integer.BYTES).put((byte) site.length).put(site)
                        .putLong(advanced.growthEpoch()).putInt(advanced.growthStage()).array();
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                if (bytes.length < 1 + Long.BYTES + Integer.BYTES) throw new IllegalArgumentException("truncated resource-site growth payload");
                ByteBuffer input = ByteBuffer.wrap(bytes); int length = Byte.toUnsignedInt(input.get());
                if (length == 0 || bytes.length != 1 + length + Long.BYTES + Integer.BYTES) throw new IllegalArgumentException("malformed resource-site growth payload");
                byte[] site = new byte[length]; input.get(site);
                return new ResourceSiteGrowthAdvanced(new SubjectId(new String(site, StandardCharsets.UTF_8)), input.getLong(), input.getInt());
            }
        };
    }
    static PayloadCodec preparationStarted() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_preparation_started"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSitePreparationJob job = ((ResourceSitePreparationStarted) payload).job();
                byte[] id = job.id().value().getBytes(StandardCharsets.UTF_8), site = job.siteId().value().getBytes(StandardCharsets.UTF_8), intent = job.intentId().value().getBytes(StandardCharsets.UTF_8);
                if (id.length > 255 || site.length > 255 || intent.length > 255) throw new IllegalArgumentException("resource-site preparation encoding is invalid");
                return ByteBuffer.allocate(3 + id.length + site.length + intent.length).put((byte) id.length).put(id).put((byte) site.length).put(site).put((byte) intent.length).put(intent).array();
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                ByteBuffer input = ByteBuffer.wrap(bytes); if (input.remaining() < 3) throw new IllegalArgumentException("truncated resource-site preparation payload");
                String id = read(input), site = read(input), intent = read(input); if (input.hasRemaining()) throw new IllegalArgumentException("trailing resource-site preparation payload");
                return new ResourceSitePreparationStarted(new ResourceSitePreparationJob(new SubjectId(id), new SubjectId(site), new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId(intent)));
            }
        };
    }
    static PayloadCodec harvestStarted() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_harvest_started"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSiteHarvestJob job = ((ResourceSiteHarvestStarted) payload).job();
                return FrontierWorldPayloadCodecs.encodeProduction(output -> {
                    FrontierWorldPayloadCodecs.writeSubject(output, job.id()); FrontierWorldPayloadCodecs.writeSubject(output, job.taskId());
                    FrontierWorldPayloadCodecs.writeSubject(output, job.siteId()); FrontierWorldPayloadCodecs.writeSubject(output, job.workerId());
                    FrontierWorldPayloadCodecs.writeSubject(output, job.outputItemId()); FrontierWorldPayloadCodecs.writeSubject(output, job.outputSlot().containerId());
                    output.writeByte(job.outputSlot().slot()); FrontierWorldPayloadCodecs.writeString(output, job.intentId().value());
                    output.writeInt(job.progress().totalCropSlots()); output.writeInt(job.progress().completedCropSlots());
                    output.writeInt(job.progress().pendingCropSlotIndex());
                    TraversalTopologyStateCodec.write(output, job.traversal()); output.writeInt(job.traversalCursor());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierWorldPayloadCodecs.decodeProduction(bytes, input -> {
                    SubjectId id = FrontierWorldPayloadCodecs.readSubject(input).value(), task = FrontierWorldPayloadCodecs.readSubject(input).value();
                    SubjectId site = FrontierWorldPayloadCodecs.readSubject(input).value(), worker = FrontierWorldPayloadCodecs.readSubject(input).value();
                    SubjectId output = FrontierWorldPayloadCodecs.readSubject(input).value(), depot = FrontierWorldPayloadCodecs.readSubject(input).value();
                    int slot = input.readUnsignedByte(); String intent = FrontierWorldPayloadCodecs.readString(input);
                    int total = input.readInt(), completed = input.readInt(), pending = input.readInt();
                    TraversalTopology topology = TraversalTopologyStateCodec.read(input); int cursor = input.readInt();
                    return new ResourceSiteHarvestStarted(new ResourceSiteHarvestJob(id, task, site, worker, output,
                            new InventoryCustody.ContainerSlot(depot, slot), new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId(intent),
                            new ResourceSiteHarvestProgress(total, completed, pending), topology, cursor));
                });
            }
        };
    }
    static PayloadCodec harvestColdTraversalAdvanced() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_harvest_cold_traversal_advanced"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSiteHarvestColdTraversalAdvanced advanced = (ResourceSiteHarvestColdTraversalAdvanced) payload;
                return FrontierWorldPayloadCodecs.encodeProduction(output -> {
                    FrontierWorldPayloadCodecs.writeSubject(output, advanced.jobId());
                    FrontierWorldPayloadCodecs.writeSubject(output, advanced.workerId());
                    output.writeInt(advanced.nextCursor());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierWorldPayloadCodecs.decodeProduction(bytes, input -> new ResourceSiteHarvestColdTraversalAdvanced(
                        FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readSubject(input).value(), input.readInt()));
            }
        };
    }
    static PayloadCodec harvestHotTraversalAdvanced() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_harvest_hot_traversal_advanced"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSiteHarvestHotTraversalAdvanced advanced = (ResourceSiteHarvestHotTraversalAdvanced) payload;
                return FrontierWorldPayloadCodecs.encodeProduction(output -> {
                    FrontierWorldPayloadCodecs.writeSubject(output, advanced.jobId());
                    FrontierWorldPayloadCodecs.writeString(output, advanced.leaseId().value());
                    FrontierWorldPayloadCodecs.writeSubject(output, advanced.workerId());
                    FrontierWorldPayloadCodecs.writeBody(output, advanced.observedWorker());
                    output.writeInt(advanced.nextCursor());
                });
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                return FrontierWorldPayloadCodecs.decodeProduction(bytes, input -> new ResourceSiteHarvestHotTraversalAdvanced(
                        FrontierWorldPayloadCodecs.readSubject(input).value(),
                        new io.farfrontier.palemirror.frontier.v3.api.SceneLeaseId(FrontierWorldPayloadCodecs.readString(input)),
                        FrontierWorldPayloadCodecs.readSubject(input).value(), FrontierWorldPayloadCodecs.readBody(input), input.readInt()));
            }
        };
    }
    static PayloadCodec harvestCropPrepared() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_harvest_crop_prepared"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSiteHarvestCropPrepared prepared = (ResourceSiteHarvestCropPrepared) payload; byte[] job = bytes(prepared.jobId().value());
                return ByteBuffer.allocate(1 + job.length + Integer.BYTES).put((byte) job.length).put(job)
                        .putInt(prepared.cropSlotIndex()).array();
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                ByteBuffer input = ByteBuffer.wrap(bytes); String job = read(input);
                if (input.remaining() != Integer.BYTES) throw new IllegalArgumentException("malformed resource-site harvest crop preparation payload");
                return new ResourceSiteHarvestCropPrepared(new SubjectId(job), input.getInt());
            }
        };
    }
    static PayloadCodec harvestProgressed() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_harvest_progressed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSiteHarvestProgressed progressed = (ResourceSiteHarvestProgressed) payload;
                byte[] job = bytes(progressed.jobId().value());
                byte[] schedule = bytes(progressed.coldScheduleId().value());
                return ByteBuffer.allocate(1 + job.length + Integer.BYTES + Long.BYTES * 3 + 1 + 1 + schedule.length)
                        .put((byte) job.length).put(job).putInt(progressed.completedCropSlots())
                        .putLong(progressed.layoutRevision()).putLong(progressed.cellId().value())
                        .put((byte) workOutcomeTag(progressed.outcome()))
                        .put((byte) schedule.length).put(schedule).putLong(progressed.coldDueAt()).array();
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                ByteBuffer input = ByteBuffer.wrap(bytes); String job = read(input);
                if (input.remaining() < Integer.BYTES) throw new IllegalArgumentException("truncated resource-site harvest progress payload");
                int completed = input.getInt();
                if (input.remaining() < Long.BYTES * 2 + 2) throw new IllegalArgumentException("truncated resource-site cell work receipt");
                long revision = input.getLong();
                var cellId = new ResourceFieldLayout.CellId(input.getLong());
                var outcome = workOutcome(Byte.toUnsignedInt(input.get()));
                String schedule = read(input);
                if (input.remaining() != Long.BYTES) throw new IllegalArgumentException("malformed resource-site harvest progress payload");
                return new ResourceSiteHarvestProgressed(new SubjectId(job), completed, revision, cellId, outcome,
                        new io.farfrontier.palemirror.frontier.v3.api.ScheduleId(schedule), input.getLong());
            }
        };
    }
    private static int workOutcomeTag(ResourceFieldCycle.WorkOutcome outcome) {
        return switch (outcome) {
            case HARVESTED -> 1; case PLANTED -> 2; case TILLED_AND_PLANTED -> 3;
            case SKIPPED_IMMATURE -> 4; case SKIPPED_BLOCKED -> 5;
        };
    }
    private static ResourceFieldCycle.WorkOutcome workOutcome(int tag) {
        return switch (tag) {
            case 1 -> ResourceFieldCycle.WorkOutcome.HARVESTED;
            case 2 -> ResourceFieldCycle.WorkOutcome.PLANTED;
            case 3 -> ResourceFieldCycle.WorkOutcome.TILLED_AND_PLANTED;
            case 4 -> ResourceFieldCycle.WorkOutcome.SKIPPED_IMMATURE;
            case 5 -> ResourceFieldCycle.WorkOutcome.SKIPPED_BLOCKED;
            default -> throw new IllegalArgumentException("unknown resource-site cell work outcome wire tag " + tag);
        };
    }
    static PayloadCodec cellObserved() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_field_cell_observed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceFieldCellObserved observed = (ResourceFieldCellObserved) payload;
                byte[] site = bytes(observed.siteId().value()), cause = bytes(observed.causationId());
                return ByteBuffer.allocate(1 + site.length + Long.BYTES * 2 + 8 + 1 + cause.length)
                        .put((byte) site.length).put(site).putLong(observed.layoutRevision()).putLong(observed.cellId().value())
                        .put((byte) soilTag(observed.before().soil())).put((byte) cropTag(observed.before().crop()))
                        .put((byte) observed.before().growthStage())
                        .put((byte) soilTag(observed.after().soil())).put((byte) cropTag(observed.after().crop()))
                        .put((byte) observed.after().growthStage())
                        .put((byte) changeTag(observed.change())).put((byte) sourceTag(observed.source()))
                        .put((byte) cause.length).put(cause).array();
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                ByteBuffer input = ByteBuffer.wrap(bytes);
                String site = read(input);
                if (input.remaining() < Long.BYTES * 2 + 9)
                    throw new IllegalArgumentException("truncated resource-field cell observation");
                long revision = input.getLong();
                ResourceFieldLayout.CellId cellId = new ResourceFieldLayout.CellId(input.getLong());
                var before = new ResourceFieldPhysicalSurface.Condition(soil(input.get()), crop(input.get()), Byte.toUnsignedInt(input.get()));
                var after = new ResourceFieldPhysicalSurface.Condition(soil(input.get()), crop(input.get()), Byte.toUnsignedInt(input.get()));
                var change = change(input.get()); var source = source(input.get());
                String cause = read(input);
                if (input.hasRemaining()) throw new IllegalArgumentException("trailing resource-field cell observation");
                return new ResourceFieldCellObserved(new SubjectId(site), revision, cellId, before, after, change, source, cause);
            }
        };
    }
    static PayloadCodec playerBreakPrepared() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_field_player_break_prepared"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceFieldPlayerBreakPrepared prepared = (ResourceFieldPlayerBreakPrepared) payload;
                byte[] site = bytes(prepared.siteId().value()), action = bytes(prepared.actionId());
                return ByteBuffer.allocate(1 + site.length + Long.BYTES * 4 + 3 + 1 + action.length)
                        .put((byte) site.length).put(site).putLong(prepared.layoutRevision()).putLong(prepared.cellId().value())
                        .put((byte) soilTag(prepared.before().soil())).put((byte) cropTag(prepared.before().crop()))
                        .put((byte) prepared.before().growthStage())
                        .putLong(prepared.playerId().getMostSignificantBits()).putLong(prepared.playerId().getLeastSignificantBits())
                        .put((byte) action.length).put(action).array();
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                ByteBuffer input = ByteBuffer.wrap(bytes); String site = read(input);
                if (input.remaining() < Long.BYTES * 4 + 4)
                    throw new IllegalArgumentException("truncated prepared field break");
                long revision = input.getLong(); var cellId = new ResourceFieldLayout.CellId(input.getLong());
                var before = new ResourceFieldPhysicalSurface.Condition(soil(input.get()), crop(input.get()), Byte.toUnsignedInt(input.get()));
                var player = new java.util.UUID(input.getLong(), input.getLong());
                String action = read(input);
                if (input.hasRemaining()) throw new IllegalArgumentException("trailing prepared field break");
                return new ResourceFieldPlayerBreakPrepared(new SubjectId(site), revision, cellId, before, player, action);
            }
        };
    }
    private static int soilTag(ResourceFieldCycle.Soil soil) {
        return switch (soil) { case FARMLAND -> 1; case DIRT -> 2; default -> throw new IllegalArgumentException("unowned field soil cannot enter an exact observation"); };
    }
    private static ResourceFieldCycle.Soil soil(byte tag) {
        return switch (Byte.toUnsignedInt(tag)) {
            case 1 -> ResourceFieldCycle.Soil.FARMLAND;
            case 2 -> ResourceFieldCycle.Soil.DIRT;
            default -> throw new IllegalArgumentException("unknown field observation soil wire tag");
        };
    }
    private static int cropTag(ResourceFieldCycle.Crop crop) {
        return switch (crop) {
            case ABSENT -> 1; case GROWING -> 2; case MATURE -> 3;
            default -> throw new IllegalArgumentException("unowned field crop cannot enter an exact observation");
        };
    }
    private static ResourceFieldCycle.Crop crop(byte tag) {
        return switch (Byte.toUnsignedInt(tag)) {
            case 1 -> ResourceFieldCycle.Crop.ABSENT;
            case 2 -> ResourceFieldCycle.Crop.GROWING;
            case 3 -> ResourceFieldCycle.Crop.MATURE;
            default -> throw new IllegalArgumentException("unknown field observation crop wire tag");
        };
    }
    private static int changeTag(ResourceFieldCellObserved.Change change) {
        return switch (change) { case CROP_REMOVED -> 1; case SOIL_BECAME_DIRT -> 2; case UNCHANGED -> 3; };
    }
    private static ResourceFieldCellObserved.Change change(byte tag) {
        return switch (Byte.toUnsignedInt(tag)) {
            case 1 -> ResourceFieldCellObserved.Change.CROP_REMOVED;
            case 2 -> ResourceFieldCellObserved.Change.SOIL_BECAME_DIRT;
            case 3 -> ResourceFieldCellObserved.Change.UNCHANGED;
            default -> throw new IllegalArgumentException("unknown field observation change wire tag");
        };
    }
    private static int sourceTag(ResourceFieldCellObserved.Source source) {
        return switch (source) { case PLAYER -> 1; case WORLD -> 2; };
    }
    private static ResourceFieldCellObserved.Source source(byte tag) {
        return switch (Byte.toUnsignedInt(tag)) {
            case 1 -> ResourceFieldCellObserved.Source.PLAYER;
            case 2 -> ResourceFieldCellObserved.Source.WORLD;
            default -> throw new IllegalArgumentException("unknown field observation source wire tag");
        };
    }
    static PayloadCodec prepared() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_prepared"; }
            @Override public byte[] encode(FrontierPayload payload) { return preparationBytes(((ResourceSitePrepared) payload).job()); }
            @Override public FrontierPayload decode(byte[] bytes) { return new ResourceSitePrepared(readPreparation(bytes)); }
        };
    }
    private static byte[] preparationBytes(ResourceSitePreparationJob job) {
        byte[] id = bytes(job.id().value()), site = bytes(job.siteId().value()), intent = bytes(job.intentId().value());
        return ByteBuffer.allocate(3 + id.length + site.length + intent.length).put((byte) id.length).put(id).put((byte) site.length).put(site).put((byte) intent.length).put(intent).array();
    }
    private static ResourceSitePreparationJob readPreparation(byte[] bytes) {
        ByteBuffer input = ByteBuffer.wrap(bytes); if (input.remaining() < 3) throw new IllegalArgumentException("truncated resource-site preparation payload");
        String id = read(input), site = read(input), intent = read(input); if (input.hasRemaining()) throw new IllegalArgumentException("trailing resource-site preparation payload");
        return new ResourceSitePreparationJob(new SubjectId(id), new SubjectId(site), new io.farfrontier.palemirror.frontier.v3.api.PhysicalIntentId(intent));
    }
    static PayloadCodec conflictObserved() {
        return new PayloadCodec() {
            @Override public String type() { return "frontier.resource_site_conflict_observed"; }
            @Override public byte[] encode(FrontierPayload payload) {
                ResourceSiteConflictObserved conflict = (ResourceSiteConflictObserved) payload;
                byte[] site = conflict.siteId().value().getBytes(StandardCharsets.UTF_8);
                if (site.length == 0 || site.length > 255) throw new IllegalArgumentException("resource-site conflict encoding is invalid");
                return ByteBuffer.allocate(2 + site.length + Integer.BYTES * 3).put((byte) site.length).put(site)
                        .putInt(conflict.position().x()).putInt(conflict.position().y()).putInt(conflict.position().z())
                        .put((byte) conflict.producer().wireTag()).array();
            }
            @Override public FrontierPayload decode(byte[] bytes) {
                ByteBuffer input = ByteBuffer.wrap(bytes); String site = read(input);
                if (input.remaining() < Integer.BYTES * 3 + 1) throw new IllegalArgumentException("truncated resource-site conflict payload");
                BlockPosition position = new BlockPosition(input.getInt(), input.getInt(), input.getInt()); int producer = Byte.toUnsignedInt(input.get());
                if (input.hasRemaining()) throw new IllegalArgumentException("trailing resource-site conflict payload");
                return new ResourceSiteConflictObserved(new SubjectId(site), position, ResourceSiteDiagnosticProducer.requireWireTag(producer));
            }
        };
    }
    private static String read(ByteBuffer input) {
        if (!input.hasRemaining()) throw new IllegalArgumentException("truncated resource-site preparation payload"); int length = Byte.toUnsignedInt(input.get());
        if (length == 0 || input.remaining() < length) throw new IllegalArgumentException("malformed resource-site preparation payload"); byte[] value = new byte[length]; input.get(value); return new String(value, StandardCharsets.UTF_8);
    }
    private static byte[] bytes(String value) {
        byte[] encoded = value.getBytes(StandardCharsets.UTF_8);
        if (encoded.length == 0 || encoded.length > 255) throw new IllegalArgumentException("resource-site payload identity is invalid");
        return encoded;
    }
}
