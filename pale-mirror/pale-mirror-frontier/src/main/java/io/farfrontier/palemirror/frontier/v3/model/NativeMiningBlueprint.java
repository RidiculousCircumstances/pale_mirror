package io.farfrontier.palemirror.frontier.v3.model;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.extraction.*;
import io.farfrontier.palemirror.frontier.v3.model.geometry.*;
import io.farfrontier.palemirror.frontier.v3.model.land.SiteUseState;
import io.farfrontier.palemirror.frontier.v3.model.navigation.UnitNavigationProfile;
import java.util.*;

/** A finite surveyed ramp and work face. Planned removals are dependencies, never observed effects or stock. */
public final class NativeMiningBlueprint {
    public record Plan(ExtractionLayout layout, Set<SubjectId> areas) {
        public Plan { Objects.requireNonNull(layout); areas = Set.copyOf(areas); }
    }
    /** Explicit read-only geometry/rights boundary. Its producer owns the source
     * facts; compiling a ramp grants neither land nor a physical block change. */
    public record Input(FrontierWorldState geometry, SiteUseState rights, KnownBlockGeometry<NavigationBlockState> ground,
            Map<io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region,
            io.farfrontier.palemirror.frontier.v3.worldgen.SurveyedTerrain> surveys) {
        public Input(FrontierWorldState geometry, SiteUseState rights, KnownBlockGeometry<NavigationBlockState> ground) {
            this(geometry, rights, ground, Map.of());
        }
        public Input { Objects.requireNonNull(geometry); Objects.requireNonNull(rights); Objects.requireNonNull(ground); surveys = Map.copyOf(surveys); }
    }
    private NativeMiningBlueprint() { }
    /** New fields invalidate this opening only when their protected columns
     * meet its excavation, access or retained substrate. Walking to the opening
     * remains the ordinary navigation owner's responsibility. */
    public static boolean avoidsFields(ExtractionLayout layout, Collection<ResourceFieldLayout> fields) {
        var columns = ExtractionLandProtection.of(layout).developmentColumns();
        return fields.stream().flatMap(field -> field.managedSlots().stream())
                .noneMatch(point -> columns.contains(new TerrainColumn(point.x(), point.z())));
    }
    public static Optional<Plan> compile(FrontierWorldState state, SubjectId home, NativeMineralTarget target) {
        return compile(new Input(state, state.siteUses(), new DevelopmentGroundKnowledge(state)), home, target);
    }
    public static Optional<Plan> compile(Input state, SubjectId home, NativeMineralTarget target) {
        return compile(state, home, target, ignored -> { });
    }
    /** Same compilation with an optional diagnostic sink; refusal supplies no alternative facts or authority. */
    public static Optional<Plan> compile(Input state, SubjectId home, NativeMineralTarget target,
            java.util.function.Consumer<String> refusal) {
        Objects.requireNonNull(refusal);
        var policy = state.geometry().bootstrap().ruleset().extraction().nativeSources().orElseThrow();
        var material = policy.materials().stream().filter(value -> value.id().equals(target.materialId())).findFirst().orElseThrow();
        var area = state.rights().areas().get(target.areaId());
        if (area == null || area.kind() != SiteUseState.Kind.EXTRACTION || !area.extent().contains(target.source())
                || !state.rights().available(area.id(), area.kind(), home)) return refused(refusal, "SOURCE_AREA_UNAVAILABLE");
        var origin = state.geometry().bootstrap().settlements().stream().filter(value -> value.id().equals(home)).findFirst().orElseThrow();
        var source = target.source();
        var region = new io.farfrontier.palemirror.frontier.v3.model.navigation.PedestrianGeometryRevision.Region(source.x() >> 4, source.z() >> 4);
        if (!state.surveys().containsKey(region) && (Math.abs((long)source.x()-origin.anchor().x()) > policy.prospectRadius()
                || Math.abs((long)source.z()-origin.anchor().z()) > policy.prospectRadius())) return refused(refusal, "PROSPECT_RADIUS");
        long dx = (long)target.entrance().x()-target.source().x(), dz = (long)target.entrance().z()-target.source().z();
        long distance = dx*target.outward().x()+dz*target.outward().z();
        if (distance < 1 || distance > policy.cellsPerAdmission() || dx != distance*target.outward().x()
                || dz != distance*target.outward().z()) return refused(refusal, "ENTRANCE_ALIGNMENT");
        // Every new walking column descends by one block from the retained actual entrance.
        if (target.entrance().y()-(distance-1) != target.source().y()-1) return refused(refusal, "ENTRANCE_SLOPE");
        var ground = state.ground();
        var declared = new LinkedHashMap<BlockPosition,BlockExtraction.Block>();
        var after = new HashMap<BlockPosition,NavigationBlockState>();
        var areas = new HashSet<SubjectId>();
        var cells = new ArrayList<ExtractionLayout.Cell>(); var access = new ArrayList<SurfaceAnchor>();
        var sourceFacts = new HashSet<BlockPosition>();
        java.util.function.Function<BlockPosition,Optional<NavigationBlockState>> current = point -> {
            if (after.containsKey(point)) return Optional.of(after.get(point));
            // Collision probes may read a known neighboring protected volume.
            // Actual removals, substrate declarations and land admission stay separate.
            return ground.at(point).map(KnownBlockGeometry.Sample::block);
        };
        if (!contact(state, current, target.entrance())) return refused(refusal, "ENTRANCE_NOT_CLEAR");
        if (!admitArea(state, home, target.entrance().support(), areas)) return refused(refusal, "ENTRANCE_AREA_UNAVAILABLE");
        access.add(target.entrance());
        if (!retain(ground, target.entrance().support(), declared)) return refused(refusal, "ENTRANCE_SUBSTRATE_UNKNOWN");
        SurfaceAnchor previous = target.entrance(); Set<Long> dependencies = Set.of();
        for (int step = (int)distance-1; step >= 1; step--) {
            var floor = new SurfaceAnchor(new BlockPosition(target.source().x()+target.outward().x()*step,
                    target.source().y()+step-2, target.source().z()+target.outward().z()*step));
            if (!admitArea(state, home, floor.support(), areas) || !retain(ground, floor.support(), declared)) return refused(refusal, "RAMP_SUBSTRATE_OR_AREA");
            var row = new HashSet<Long>(dependencies);var cleared=new HashSet<Long>();
            // A descending edge sweeps the body at the upper contact before
            // dropping. Two clear blocks prove a station, not that transition.
            for (int height : List.of(3,2,1)) {
                var point = floor.support().offset(0,height,0); var known = current.apply(point);
                if (known.isEmpty()) return refused(refusal, "RAMP_BLOCK_UNKNOWN");
                if (known.orElseThrow().kind().equals("minecraft:air") || known.orElseThrow().kind().equals("minecraft:cave_air")) continue;
                var definition = state.geometry().bootstrap().ruleset().extraction().definitionFor(
                        new BlockExtraction.Block(known.orElseThrow().kind(), known.orElseThrow().properties()));
                if (definition.isEmpty()) return refused(refusal, "RAMP_BLOCK_NOT_EXTRACTABLE:" + known.orElseThrow().kind());
                if (ground.at(point).filter(value -> value.permission() == KnownBlockGeometry.Sample.Permission.PUBLIC).isEmpty())
                    return refused(refusal, "RAMP_BLOCK_PROTECTED");
                if (!admitArea(state, home, point, areas) || !sourceFacts.add(point)) return refused(refusal, "RAMP_AREA_OR_REPEATED_CUT");
                long id = cells.size()+1L;
                cells.add(new ExtractionLayout.Cell(id, point, previous, definition.orElseThrow(), row));
                after.put(point,new NavigationBlockState(definition.orElseThrow().after().kind(),definition.orElseThrow().after().properties()));
                row.add(id);cleared.add(id);
            }
            if (!contact(state,current,floor) || !traversable(state,current,previous,floor)) return refused(refusal, "RAMP_CONTACT_OR_EDGE");
            access.add(floor); previous = floor; dependencies = cleared.isEmpty()?dependencies:Set.copyOf(cleared);
        }
        var observed = ground.at(target.source()).filter(value -> value.permission() == KnownBlockGeometry.Sample.Permission.PUBLIC)
                .map(KnownBlockGeometry.Sample::block);
        if (observed.isEmpty() || !material.before().equals(new BlockExtraction.Block(observed.orElseThrow().kind(),observed.orElseThrow().properties()))
                || sourceFacts.contains(target.source())) return refused(refusal, "SOURCE_BLOCK_MISMATCH_OR_UNKNOWN");
        if (!admitArea(state,home,target.source(),areas)) return refused(refusal, "SOURCE_AREA_CANNOT_ADMIT");
        var head=target.source().offset(0,1,0);var headBlock=current.apply(head);
        if(headBlock.isEmpty())return refused(refusal, "HEAD_BLOCK_UNKNOWN");
        if(!headBlock.orElseThrow().kind().equals("minecraft:air") && !headBlock.orElseThrow().kind().equals("minecraft:cave_air")) {
            var header=state.geometry().bootstrap().ruleset().extraction().definitionFor(new BlockExtraction.Block(headBlock.orElseThrow().kind(),headBlock.orElseThrow().properties()));
            if(header.isEmpty())return refused(refusal, "HEAD_BLOCK_NOT_EXTRACTABLE:" + headBlock.orElseThrow().kind());
            if(ground.at(head).filter(value->value.permission()==KnownBlockGeometry.Sample.Permission.PUBLIC).isEmpty())
                return refused(refusal, "HEAD_BLOCK_PROTECTED");
            if(!admitArea(state,home,head,areas) || !sourceFacts.add(head))return refused(refusal, "HEAD_AREA_OR_REPEATED_CUT");
            long id=cells.size()+1L;cells.add(new ExtractionLayout.Cell(id,head,previous,header.orElseThrow(),dependencies));
            var needed=new HashSet<>(dependencies);needed.add(id);dependencies=Set.copyOf(needed);
            after.put(head,new NavigationBlockState(header.orElseThrow().after().kind(),header.orElseThrow().after().properties()));
        }
        cells.add(new ExtractionLayout.Cell(cells.size()+1L,target.source(),previous,material,dependencies));
        after.put(target.source(),new NavigationBlockState(material.after().kind(),material.after().properties()));
        var faceFloor=new SurfaceAnchor(target.source().offset(0,-1,0));
        if(!admitArea(state,home,faceFloor.support(),areas) || !retain(ground,faceFloor.support(),declared) || !contact(state,current,faceFloor)
                || !traversable(state,current,previous,faceFloor))return refused(refusal, "FACE_SUBSTRATE_CONTACT_OR_EDGE");
        access.add(faceFloor);
        sourceFacts.add(target.source());
        if (material.before().kind().endsWith("_ore"))
            extendVein(state, home, material, cells, access, after, declared, areas, sourceFacts, policy.cellsPerAdmission());
        if (cells.size() > policy.cellsPerAdmission()) return refused(refusal, "LAYOUT_CELL_LIMIT");
        // A legal ceiling above standing height is still part of the exact
        // saved predecessor. Retain its native volume; do not declare a cut or
        // assume every clearance probe is AIR (the last face is a flat edge).
        for (var station : access) for (int height = 1; height <= 3; height++) {
            var point = station.support().offset(0, height, 0);
            if (sourceFacts.contains(point) || point.equals(target.source())) continue;
            var sample = ground.at(point).filter(value -> value.permission() == KnownBlockGeometry.Sample.Permission.PUBLIC);
            if (sample.isEmpty()) return refused(refusal, "CEILING_BLOCK_UNKNOWN");
            var block = sample.orElseThrow().block();
            if (!block.kind().equals("minecraft:air") && !block.kind().equals("minecraft:cave_air")) {
                if (!admitArea(state, home, point, areas)) return refused(refusal, "CEILING_AREA_UNAVAILABLE");
                declared.put(point, new BlockExtraction.Block(block.kind(), block.properties()));
            }
        }
        // Clearance comes from the exact survey and retained removal graph. No AIR substrate is fabricated or projected.
        declared.keySet().removeAll(sourceFacts); declared.remove(target.source());
        return Optional.of(new Plan(ExtractionLayout.surveyed(cells,access,target.entrance(),declared),areas));
    }
    /** Add only known faces that can actually be worked from a retained contact.
     * A bounded admission can stop inside a vein; it never credits unexplored ore. */
    private static void extendVein(Input state, SubjectId home, BlockExtraction.Definition material,
            List<ExtractionLayout.Cell> cells, List<SurfaceAnchor> access,
            Map<BlockPosition, NavigationBlockState> after, Map<BlockPosition, BlockExtraction.Block> declared,
            Set<SubjectId> areas, Set<BlockPosition> cuts, int limit) {
        var frontier = new ArrayDeque<SurfaceAnchor>();
        frontier.add(access.getLast());
        while (!frontier.isEmpty() && cells.size() < limit) {
            var from = frontier.removeFirst();
            for (var facing : List.of(FacilityFacing.NORTH, FacilityFacing.EAST, FacilityFacing.SOUTH, FacilityFacing.WEST)) {
                var source = from.support().offset(facing.x(), 1, facing.z());
                var sample = state.ground().at(source);
                if (cuts.contains(source) || declared.containsKey(source) || sample.isEmpty()
                        || sample.orElseThrow().permission() != KnownBlockGeometry.Sample.Permission.PUBLIC) continue;
                var block = sample.orElseThrow().block();
                if (!material.before().equals(new BlockExtraction.Block(block.kind(), block.properties()))) continue;
                var floor = new SurfaceAnchor(source.offset(0, -1, 0));
                var nextAreas = new HashSet<>(areas);
                var nextTerrain = new LinkedHashMap<>(declared);
                if (!admitArea(state, home, source, nextAreas)
                        || !admitArea(state, home, floor.support(), nextAreas)
                        || cuts.contains(floor.support()) || !retain(state.ground(), floor.support(), nextTerrain)) continue;
                var nextAfter = new HashMap<>(after);
                var additions = new ArrayList<ExtractionLayout.Cell>();
                // Sequential faces share their already planned opening and retain
                // its dependencies, so no face can start before access exists.
                var dependencies = new HashSet<>(Set.of(cells.getLast().id()));
                // The layout also requires direct proof of the worker's two
                // standing-clearance cuts, even when transitively completed.
                for (var cell : cells)
                    if (cell.source().equals(from.support().offset(0, 1, 0))
                            || cell.source().equals(from.support().offset(0, 2, 0)))
                        dependencies.add(cell.id());
                boolean clear = true;
                for (int height : List.of(3, 2, 1)) {
                    var point = floor.support().offset(0, height, 0);
                    var observed = state.ground().at(point);
                    if (nextAfter.containsKey(point)) continue;
                    if (observed.isEmpty()) { clear = false; break; }
                    var value = observed.orElseThrow().block();
                    if (value.kind().equals("minecraft:air") || value.kind().equals("minecraft:cave_air")) continue;
                    var definition = state.geometry().bootstrap().ruleset().extraction()
                            .definitionFor(new BlockExtraction.Block(value.kind(), value.properties()));
                    if (definition.isEmpty() || declared.containsKey(point)
                            || observed.orElseThrow().permission() != KnownBlockGeometry.Sample.Permission.PUBLIC
                            || !admitArea(state, home, point, nextAreas)) { clear = false; break; }
                    long id = cells.size() + additions.size() + 1L;
                    additions.add(new ExtractionLayout.Cell(id, point, from, definition.orElseThrow(), Set.copyOf(dependencies)));
                    dependencies.add(id);
                    var removed = definition.orElseThrow().after();
                    nextAfter.put(point, new NavigationBlockState(removed.kind(), removed.properties()));
                }
                if (!clear || additions.isEmpty() || cells.size() + additions.size() > limit) continue;
                java.util.function.Function<BlockPosition, Optional<NavigationBlockState>> geometry = point ->
                        nextAfter.containsKey(point) ? Optional.of(nextAfter.get(point)) : state.ground().at(point).map(KnownBlockGeometry.Sample::block);
                if (!contact(state, geometry, floor) || !traversable(state, geometry, from, floor)) continue;
                cells.addAll(additions);
                additions.forEach(cell -> cuts.add(cell.source()));
                after.putAll(nextAfter); declared.putAll(nextTerrain); areas.addAll(nextAreas);
                access.add(floor); frontier.addLast(floor);
            }
        }
    }
    private static Optional<Plan> refused(java.util.function.Consumer<String> refusal, String reason) {
        refusal.accept(reason); return Optional.empty();
    }
    /** Stable selection proof. The reducer rejects changed clearing/substrate facts instead of accepting another cut. */
    public static String signature(Plan plan) {
        try {
            var bytes=new java.io.ByteArrayOutputStream();var out=new java.io.DataOutputStream(bytes);
            out.writeUTF("native-cut-v1");out.writeInt(plan.layout().cells().size());
            for(var cell:plan.layout().cells()) {
                out.writeLong(cell.id());position(out,cell.source());position(out,cell.workstation().support());out.writeUTF(cell.definition().id());
                out.writeInt(cell.prerequisites().size());for(long id:cell.prerequisites().stream().sorted().toList())out.writeLong(id);
            }
            out.writeInt(plan.layout().terrainSupports().size());
            for(var entry:plan.layout().terrainSupports().entrySet().stream().sorted(Comparator.comparingLong(value->plan.layout().terrainIds().get(value.getKey()))).toList()) {
                out.writeLong(plan.layout().terrainIds().get(entry.getKey()));position(out,entry.getKey());out.writeUTF(entry.getValue().kind());
                out.writeInt(entry.getValue().properties().size());for(var property:new TreeMap<>(entry.getValue().properties()).entrySet()) {out.writeUTF(property.getKey());out.writeUTF(property.getValue());}
            }
            out.writeInt(plan.layout().accessSurfaces().size());for(var surface:plan.layout().accessSurfaces())position(out,surface.support());
            position(out,plan.layout().entrance().support());out.writeInt(plan.areas().size());for(var area:plan.areas().stream().sorted().toList())out.writeUTF(area.value());
            out.flush();return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch(java.io.IOException|java.security.NoSuchAlgorithmException impossible) {throw new IllegalStateException(impossible);}
    }
    private static void position(java.io.DataOutputStream out,BlockPosition point)throws java.io.IOException {out.writeInt(point.x());out.writeInt(point.y());out.writeInt(point.z());}
    /** Append another selected surveyed face, retaining every old source identity and depletion record. */
    public static ExtractionLayout append(ExtractionLayout prior,ExtractionLayout addition) {
        if(!prior.fixedBlocks().isEmpty() || !addition.fixedBlocks().isEmpty() || prior.storageSocket().isPresent() || addition.storageSocket().isPresent())
            throw new IllegalArgumentException("native face append cannot change authored infrastructure");
        long offset=prior.cells().stream().mapToLong(ExtractionLayout.Cell::id).max().orElse(0);
        var cells=new ArrayList<>(prior.cells());
        for(var cell:addition.cells())cells.add(new ExtractionLayout.Cell(Math.addExact(offset,cell.id()),cell.source(),cell.workstation(),cell.definition(),
                cell.prerequisites().stream().map(id->Math.addExact(offset,id)).collect(java.util.stream.Collectors.toSet())));
        var terrain=new LinkedHashMap<>(prior.terrainSupports());var ids=new LinkedHashMap<>(prior.terrainIds());
        long terrainId=ids.values().stream().mapToLong(Long::longValue).max().orElse(0);
        for(var entry:addition.terrainSupports().entrySet().stream().sorted(Comparator.comparingLong(value->addition.terrainIds().get(value.getKey()))).toList()) {
            var old=terrain.putIfAbsent(entry.getKey(),entry.getValue());
            if(old!=null && !old.equals(entry.getValue()))throw new IllegalArgumentException("native face contradicts retained terrain");
            if(old==null)ids.put(entry.getKey(),++terrainId);
        }
        var surfaces=new LinkedHashSet<>(prior.accessSurfaces());surfaces.addAll(addition.accessSurfaces());
        return new ExtractionLayout(cells,prior.fixedBlocks(),List.copyOf(surfaces),prior.entrance(),prior.storageSocket(),prior.storagePort(),
                prior.infrastructureIds(),terrain,ids);
    }
    private static boolean contact(Input state,
            java.util.function.Function<BlockPosition,Optional<NavigationBlockState>> blocks, SurfaceAnchor surface) {
        return KnownBlockCollision.referenceContact(state.geometry().navigationGeometry(),blocks,surface,UnitNavigationProfile.VILLAGER);
    }
    private static boolean traversable(Input state,
            java.util.function.Function<BlockPosition,Optional<NavigationBlockState>> blocks, SurfaceAnchor from, SurfaceAnchor to) {
        NavigationCollisionView collisions = point -> blocks.apply(point).flatMap(block -> KnownBlockCollision.resolve(state.geometry().navigationGeometry(),block));
        for (var origin : NavigationBodyGeometry.contacts(collisions,from,UnitNavigationProfile.VILLAGER,.5,.5))
            for (var target : NavigationBodyGeometry.contacts(collisions,to,UnitNavigationProfile.VILLAGER,.5,.5))
                if (NavigationBodyGeometry.traversable(collisions,UnitNavigationProfile.VILLAGER,origin,target)) return true;
        return false;
    }
    private static boolean retain(KnownBlockGeometry<NavigationBlockState> ground,BlockPosition position,Map<BlockPosition,BlockExtraction.Block> result) {
        var sample = ground.at(position).filter(value -> value.permission() == KnownBlockGeometry.Sample.Permission.PUBLIC);
        if (sample.isEmpty()) return false;
        var block = sample.orElseThrow().block();result.put(position,new BlockExtraction.Block(block.kind(),block.properties()));return true;
    }
    private static boolean admitArea(Input state,SubjectId home,BlockPosition position,Set<SubjectId> areas) {
        var area=state.rights().candidate(home,SiteUseState.Kind.EXTRACTION,position);
        if(area.isEmpty())return false;areas.add(area.orElseThrow().id());return true;
    }
}
