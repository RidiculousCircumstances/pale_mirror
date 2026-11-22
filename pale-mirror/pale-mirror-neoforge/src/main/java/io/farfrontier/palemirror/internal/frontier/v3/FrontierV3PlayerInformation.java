package io.farfrontier.palemirror.internal.frontier.v3;

import io.farfrontier.palemirror.frontier.v3.api.SubjectId;
import io.farfrontier.palemirror.frontier.v3.model.*;
import io.farfrontier.palemirror.frontier.v3.model.ownership.*;
import io.farfrontier.palemirror.internal.presentation.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

/** Player-only read projection over published independent owners. No reconstructed world state,
 * domain commands, automatic chunk demand or alternative economic authority. */
final class FrontierV3PlayerInformation {
    private sealed interface Target permits Building, Field {
        Settlement home(); SubjectId id(); BlockPosition position();
    }
    private record Building(Settlement home, SettlementStructure structure, BlockPosition position) implements Target {
        public SubjectId id() { return structure.id(); }
    }
    private record Field(Settlement home, ResourceSite site, BlockPosition position) implements Target {
        public SubjectId id() { return site.id(); }
    }
    private final FrontierV3PersistentHost host;
    private final Map<SubjectId, Target> targets = new LinkedHashMap<>();
    private final Map<Long, List<Target>> columns = new HashMap<>();
    private final Map<SubjectId, Object> fieldInputs = new HashMap<>();
    private SubjectId next;
    private int fieldCursor;
    FrontierV3PlayerInformation(FrontierV3PersistentHost host) {
        this.host = host;
        for (var home : host.bootstrap().settlements()) for (var structure : home.structures())
            targets.put(structure.id(), new Building(home, structure, FrontierReadabilityPlan.structureBoardPosition(structure, StructureCondition.INTACT)));
        index();
    }
    private void index() {
        columns.clear(); targets.values().forEach(target -> columns.computeIfAbsent(
                new net.minecraft.world.level.ChunkPos(target.position().x() >> 4, target.position().z() >> 4).toLong(), ignored -> new ArrayList<>()).add(target));
    }
    void advance(ServerLevel level, FrontierV3PhysicalTransitionBudget budget) {
        if (level.players().isEmpty()) return;
        var owners = host.equipmentBindings(); if (owners == null) return;
        boolean changed = false;
        var homes = host.bootstrap().settlements();
        for (int scanned = 0; scanned < Math.min(4, homes.size()) && budget.tryStart(); scanned++) {
            var home = homes.get(Math.floorMod(fieldCursor++, homes.size()));
            var handle = owners.cultivations().get(home.id()); var fields = handle == null ? null : handle.state().map(CultivationOwnerState::fields).orElse(null);
            if (fields == null || fieldInputs.get(home.id()) == fields.declarations()) continue;
            targets.values().removeIf(target -> target instanceof Field && target.home().id().equals(home.id()));
            fields.declarations().keySet().forEach(id -> {
                var site = fields.descriptor(host.bootstrap(), id);
                targets.put(id, new Field(home, site, FrontierReadabilityPlan.fieldBoardPosition(host.bootstrap(), site)));
            });
            fieldInputs.put(home.id(), fields.declarations()); changed = true;
        }
        if (changed) index();
        var visible = new TreeMap<SubjectId, Target>();
        FrontierV3PhysicalDemand.forEachRequestedChunk(level, column -> columns.getOrDefault(column.toLong(), List.of())
                .forEach(target -> visible.put(target.id(), target)));
        if (visible.isEmpty()) return;
        var candidates = new ArrayList<>(visible.values()); int start = 0;
        if (next != null) while (start < candidates.size() && candidates.get(start).id().compareTo(next) < 0) start++;
        start %= candidates.size();
        for (int count = 0; count < Math.min(8, candidates.size()) && budget.tryStart(); count++) {
            var target = candidates.get((start + count) % candidates.size());
            next = candidates.get((start + count + 1) % candidates.size()).id();
            if (!host.presentationReady(new net.minecraft.world.level.ChunkPos(target.position().x() >> 4, target.position().z() >> 4))) continue;
            FrontierV3OwnedBoardDisplay.project(level, FrontierV3ObjectBoardLedger.get(level), board(target, owners));
        }
    }
    private FrontierObjectBoard board(Target target, FrontierV3SecurityOwners.Bindings owners) {
        String kind; String status; var scope = FrontierObjectBoard.Scope.LOCAL;
        if (target instanceof Building building) {
            kind = label(building.structure().kind());
            status = building.structure().kind() == StructureKind.HALL ? population(target.home()) + " residents · " + guards(owners, target.home()) + " guards"
                    : "Workplaces " + building.structure().definition().workplaces().size() + " · Seats " + building.structure().definition().seats().size();
            if (building.structure().kind() == StructureKind.HALL) scope = FrontierObjectBoard.Scope.LANDMARK;
        } else {
            var field = (Field)target; var owner = owners.cultivations().get(field.home().id());
            var state = owner == null ? null : owner.state().orElse(null);
            kind = label(field.site().kind()); status = state == null ? "Recovering" : state.fields().site(field.id()).phase().name();
        }
        String text = target.home().displayName() + "\n" + kind + "\n" + status;
        return new FrontierObjectBoard(target.id(), target.position(), FrontierObjectBoard.Tone.SETTLEMENT, scope, clip(text, 120));
    }
    boolean resident(ServerLevel level, ServerPlayer player, Entity entity) {
        if (player.level() != level || entity.level() != level || !player.getMainHandItem().isEmpty() || player.distanceToSqr(entity) > 64) return false;
        var declaration = FrontierV3ActorCarrierComposition.declaredBy(entity).orElse(null);
        var person = declaration == null ? null : host.residents().get(declaration.actorId());
        var physical = person == null || person.failed() ? null : person.bodyView().map(value -> value.state().body()).orElse(null);
        var authority = person == null || person.failed() ? null : person.authorityView().map(value -> value.state()).orElse(null);
        if (physical == null || authority == null || authority.profile().isEmpty() || !FrontierV3ActorBodyRecognition.recorded(level, physical, entity)) return false;
        var owners = host.equipmentBindings(); if (owners == null) return false;
        var profile = authority.profile().orElseThrow(); var home = home(profile.settlementId());
        var personal = owners.behaviours().get(home.id());
        var job = personal == null ? null : personal.state().map(value -> value.jobs().get(profile.id())).orElse(null);
        if (job != null && !authority.current().map(ResidentAuthorityState.Grant::execution).equals(Optional.of(job.admission().successor()))) job = null;
        String task = job == null ? authority.current().map(value -> label(value.execution().activityKind())).orElse("Free time")
                : job.routine().map(FrontierV3PlayerInformation::label).orElse(label(job.purpose()));
        // Absence of a household routine does not mean absence of an owned
        // field/production/guard activity. Assignment alone is not proof of
        // working either; native movement below supplies its observed status.
        String activity = job == null ? authority.current().isPresent() ? "Assigned" : "Idle" : label(job.phase());
        if (entity instanceof Mob mob) {
            var navigation = FrontierV3MinecraftGoalNavigation.observation(mob);
            if (!navigation.status().equals("IDLE")) activity = label(navigation.status());
        }
        var household = owners.activities().get(home.id());
        var need = household == null ? null : household.state().map(value -> value.people().get(profile.id())).orElse(null);
        var nutrition = need == null ? null : need.nutrition().accrueThrough(level.getGameTime(), host.bootstrap().ruleset().residentLife(),
                profile.characteristics().effectiveMetabolismPermille(level.getGameTime()));
        PaleMirrorPlayerPresentation.inspect(player, "frontier-v3:resident:" + profile.id().value(),
                FrontierV3ResidentCard.fromOwned(profile, home.displayName(), task, activity, nutrition, level.getGameTime(), authority));
        return true;
    }
    boolean display(ServerLevel level, ServerPlayer player, Entity entity) {
        if (player.level() != level || entity.level() != level || !player.getMainHandItem().isEmpty() || player.distanceToSqr(entity) > 64) return false;
        String declared = entity.getPersistentData().getString(FrontierV3OwnedBoardDisplay.OWNER_KEY);
        if (declared.isBlank()) return false;
        Target target;
        try { target = targets.get(new SubjectId(declared)); } catch (IllegalArgumentException invalid) { return false; }
        var owners = host.equipmentBindings();
        if (target == null || owners == null || !FrontierV3OwnedBoardDisplay.isCurrentOwnedBoard(level, entity, board(target, owners))) return false;
        present(player, target, owners); return true;
    }
    boolean building(ServerLevel level, ServerPlayer player, BlockPos position) {
        if (player.level() != level || !player.getMainHandItem().isEmpty() || player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(position)) > 64
                || !FrontierV3LoadedWorld.ready(level, position)) return false;
        var block = level.getBlockState(position).getBlock();
        if (block instanceof net.minecraft.world.level.block.DoorBlock || block instanceof net.minecraft.world.level.block.FenceGateBlock
                || block instanceof net.minecraft.world.level.block.TrapDoorBlock || level.getBlockEntity(position) instanceof net.minecraft.world.Container) return false;
        var claim = FrontierV3GrayboxLedger.get(level).claim(position); if (claim == null || claim.deferred()
                || claim.targetTag() != PhysicalDeltaSemanticTargetKind.SETTLEMENT_STRUCTURE.wireTag()) return false;
        var target = targets.get(new SubjectId(claim.owner())); var owners = host.equipmentBindings();
        if (!(target instanceof Building) || owners == null || !level.getBlockState(position).equals(FrontierV3GrayboxPalette.block(StructureMaterial.require(claim.material())))) return false;
        present(player, target, owners); return true;
    }
    private void present(ServerPlayer player, Target target, FrontierV3SecurityOwners.Bindings owners) {
        var lines = new ArrayList<String>(); var home = target.home();
        String title = home.displayName() + " · " + (target instanceof Building building ? title(building.structure().kind()) : title(((Field)target).site().kind()));
        lines.add("Settlement: " + home.displayName());
        if (target instanceof Building building) lines.add("Workplaces: " + building.structure().definition().workplaces().size() + " · Seats: " + building.structure().definition().seats().size());
        lines.add("Residents: " + population(home) + " · Guards: " + guards(owners, home));
        var economy = owners.economies().get(home.id());
        economy.state().ifPresent(value -> lines.add("Guard demand: " + value.guardTarget() + " · Recruiting: " + (value.pending().isPresent() ? "yes" : "no")));
        var stock = owners.resources().get(home.id());
        if (stock != null) stock.state().ifPresent(value -> {
            lines.add("Food: Bread " + value.resources().totalQuantity(home.id(), "minecraft:bread") + " · Wheat " + value.resources().totalQuantity(home.id(), "minecraft:wheat"));
            lines.add("Fuel: Coal " + value.resources().totalQuantity(home.id(), "minecraft:coal") + " · Charcoal " + value.resources().totalQuantity(home.id(), "minecraft:charcoal"));
        });
        owners.finance().state().ifPresent(value -> {
            var money = FinancialAccountReport.read(value.ledger(), home.id());
            lines.add("Treasury: " + money.balance().raw() / 1_000_000.0 + " · Available " + money.availableToCommit().raw() / 1_000_000.0);
        });
        for (var handle : owners.stations().values()) handle.state().filter(value -> target instanceof Building building
                && value.station().facilityId().equals(building.id())).ifPresent(value -> lines.add("Station: " + label(value.station().capability())
                        + " · " + (value.machine().operation().isPresent() ? "Working" : value.supply().isPresent() ? "Waiting for supplies" : "Idle")));
        if (target instanceof Field field) {
            var handle = owners.cultivations().get(home.id());
            if (handle != null) handle.state().ifPresent(value -> {
                lines.add("Field: " + value.fields().site(field.id()).phase() + " · Cells " + value.fields().cycle(field.id()).layout().cells().size());
                lines.add("Workers: " + value.jobs().values().stream().filter(job -> job.site().equals(field.id())).count());
            });
        }
        if (target instanceof Building building && building.structure().kind() == StructureKind.HALL) {
            var trade = owners.trades().get(home.id());
            if (trade != null) trade.state().ifPresent(value -> {
                lines.add("Trade: " + (value.job().isPresent() || value.group().isPresent() ? "Delivery active" : "No active delivery"));
                value.intents().stream().limit(64).forEach(intent -> lines.add(label(intent.side()) + " " + intent.itemKind() + " ×" + intent.quantity()
                        + " · Limit " + intent.limit().raw() / 1_000_000.0));
            });
        }
        var pages = new ArrayList<PlayerContextCard>();
        for (int at = 0; at < lines.size(); at += 8) pages.add(new PlayerContextCard(clip(title, 72),
                lines.subList(at, Math.min(at + 8, lines.size())).stream().map(line -> clip(line, 112)).toList(), 0xF4B942));
        PaleMirrorPlayerPresentation.inspectPages(player, "frontier-v3:board:" + target.id().value(), pages);
    }
    Map<String, Object> layout(String id) {
        var home = host.bootstrap().settlements().stream().filter(value -> value.id().value().equals(id)).findFirst().orElse(null);
        if (home == null) return Map.of("status", "unknown_settlement");
        var rows = new ArrayList<Map<String, Object>>(); Map<String, Object> hall = Map.of();
        for (var target : targets.values()) if (target instanceof Building building && building.home().id().equals(home.id())) {
            var position = building.position();
            var row = FrontierV3EconomyProjection.row("id", building.id(), "kind", building.structure().kind(), "boardPosition", position,
                    "position", new BlockPosition(position.x(), position.y() - 2, position.z()), "seats", building.structure().definition().seats().size());
            rows.add(row); if (building.structure().kind() == StructureKind.HALL) hall = row;
        }
        return FrontierV3EconomyProjection.row("status", "ok", "name", home.displayName(), "position", home.anchor(), "hall", hall, "buildings", rows);
    }
    private Settlement home(SubjectId id) { return host.bootstrap().settlements().stream().filter(value -> value.id().equals(id)).findFirst().orElseThrow(); }
    private long population(Settlement home) { return home.residents().stream().map(person -> host.residents().get(person.id())).filter(Objects::nonNull)
            .filter(person -> person.authorityView().filter(value -> value.state().alive()).isPresent()).count(); }
    private static int guards(FrontierV3SecurityOwners.Bindings owners, Settlement home) {
        var security = owners.homes().get(home.id()); return security == null ? 0 : security.view().map(value -> value.state().appointments().size()).orElse(0);
    }
    private static String label(Object value) { return value instanceof StructureKind kind ? FrontierReadabilityPlan.structureName(kind) : value.toString().replace('_', ' '); }
    private static String title(Object value) { var text = label(value).toLowerCase(Locale.ROOT); return Arrays.stream(text.split(" "))
            .map(word -> Character.toUpperCase(word.charAt(0)) + word.substring(1)).collect(java.util.stream.Collectors.joining(" ")); }
    private static String clip(String value, int length) { return value.substring(0, Math.min(length, value.length())); }
}
